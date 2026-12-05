package app.apexview

import kotlin.math.abs
import kotlin.math.max

internal data class OvertakeOptions(
    val predictor: Boolean = true, val confirmed: Boolean = true, val thresholdMs: Int = 200,
    val sc: Boolean = true, val vsc: Boolean = true, val favouriteOnly: Boolean = false,
    val favourites: Set<String> = emptySet(), val sound: Boolean = false,
    val size: Int = 100, val opacity: Int = 90,
    val durationMs: Int = OvertakeDuration.DEFAULT,
) {
    val enabled get() = predictor || confirmed
    fun permits(a: String, b: String) = !favouriteOnly || a in favourites || b in favourites
}
internal object OvertakeDuration {
    const val DEFAULT=1000
    const val ENTER=120
    const val EXIT=180
    const val MIN=1000
    const val MAX=3000
    const val STEP=100
    val choices=(MIN..MAX step STEP).toList()
    fun valid(ms:Int)=ms in MIN..MAX && ms%STEP==0
    fun normalize(ms:Int)=if(valid(ms))ms else DEFAULT
    fun label(ms:Int):String {
        val value=normalize(ms)
        val fraction=(value%1000)/100
        return (value/1000).toString()+(if(fraction==0)"" else "."+fraction)+" sec"
    }
    fun fromSlider(value:Float):Int=if(value.isFinite()) (kotlin.math.round(value).toInt().coerceIn(MIN/STEP,MAX/STEP))*STEP else DEFAULT
    fun hold(ms:Int)=normalize(ms)-ENTER-EXIT
}
internal object OvertakeGap {
    private val setting = Regex("[0-9]+(?:[.,][0-9]{1,3})?")
    private val feed = Regex("\\+?[0-9]+(?:\\.[0-9]{1,3})?")
    private fun parse(s: String): Int? {
        val pieces = s.removePrefix("+").replace(',', '.').split('.')
        val whole = pieces[0].toIntOrNull()?.takeIf { it in 0..1000 } ?: return null
        return whole * 1000 + (pieces.getOrNull(1)?.padEnd(3, '0')?.toIntOrNull() ?: 0)
    }
    fun setting(s: String): Int? = s.trim().takeIf(setting::matches)?.let(::parse)?.takeIf { it in 1..5000 }
    fun feed(s: String?): Int? = s?.trim()?.takeIf(feed::matches)?.let(::parse)
    fun format(ms: Int) = (ms / 1000).toString() + "." + (ms % 1000).toString().padStart(3, '0')
}
internal enum class OvertakeCondition { CLEAR, SC, VSC, RED }
internal enum class OvertakeKind { PREDICTION, CONFIRMED }
internal data class OvertakeHint(val driver: String, val utc: Long, val count: Int)
internal data class OvertakeCar(val id: String, val rank: Int, val distance: Double,
    val gap: Int?, val timingUtc: Long, val active: Boolean,
    val gapUtc: Long? = timingUtc)
internal data class OvertakeFrame(val utc: Long, val cars: List<OvertakeCar>, val condition: OvertakeCondition,
    val hints: List<OvertakeHint> = emptyList(), val subscriptionUtc: Long? = null)
internal data class OvertakeEvent(val kind: OvertakeKind, val driver: String, val opponent: String,
    val utc: Long, val gap: Int? = null, val fromRank: Int? = null, val toRank: Int? = null,
    val condition: OvertakeCondition = OvertakeCondition.CLEAR, val provider: Boolean = false)

/** Fail closed if rank, lap-distance, or fresh physical evidence is missing.
 * A provider count is not proof of the identity of a passed car. */
internal class OvertakeEngine(private val options: OvertakeOptions) {
    private data class Battle(var latched: Boolean, var apart: Long? = null)
    private data class Evidence(var sign: Int = 0, var physical: Long? = null,
        var rank: Long? = null, var from: Int? = null, var to: Int? = null,
        var lastA: OvertakeCar? = null, var lastB: OvertakeCar? = null, var seen: Long = 0L,
        var classifiedBehind: Boolean? = null, var behindRank: Int? = null)
    private val battles = HashMap<Pair<String,String>,Battle>()
    private val evidence = HashMap<Pair<String,String>,Evidence>()
    private var previous: OvertakeFrame? = null
    private var subscriptionUtc: Long? = null
    var predictions = 0; private set
    var confirmations = 0; private set
    var providerMatches = 0; private set
    var suppressed = 0; private set
    fun reset() { previous = null; subscriptionUtc = null; battles.clear(); evidence.clear() }
    fun allowed(c: OvertakeCondition) = when(c) {
        OvertakeCondition.RED -> false
        OvertakeCondition.SC -> options.sc
        OvertakeCondition.VSC -> options.vsc
        else -> true
    }
    private fun valid(c: OvertakeCar,t: Long) = c.active && c.rank > 0 && c.distance.isFinite() &&
        t - c.timingUtc in 0..5000L
    private fun near(a: OvertakeCar,b: OvertakeCar) = abs(a.distance-b.distance) <= .045
    private fun sign(d: Double) = when { d > .00035 -> 1; d < -.00035 -> -1; else -> 0 }
    fun advance(frame: OvertakeFrame): List<OvertakeEvent> {
        if (!options.enabled || !allowed(frame.condition)) { reset(); return emptyList() }
        val baseline=frame.subscriptionUtc
        if(baseline!=null&&(subscriptionUtc==null||baseline>requireNotNull(subscriptionUtc))){
            reset();subscriptionUtc=baseline
        }
        if (previous?.utc == frame.utc) return emptyList()
        if (previous?.let { frame.utc < it.utc || frame.utc-it.utc > 1500 } == true) reset()
        val before = previous
        if(baseline!=null)subscriptionUtc=maxOf(subscriptionUtc?:baseline,baseline)
        previous = frame
        val old = before?.cars?.associateBy { it.id }.orEmpty()
        val validCars = frame.cars.filter { valid(it,frame.utc) }
        val rankGroups = validCars.groupBy { it.rank }
        val ranked = rankGroups.values.filter { it.size == 1 }.map { it.single() }.sortedBy { it.rank }
        val events = ArrayList<OvertakeEvent>()
        if (options.predictor) for (i in 1 until ranked.size) {
            val a=ranked[i]; val b=ranked[i-1]; val pair=a.id to b.id; val gap=a.gap
            if (a.rank != b.rank+1 || gap == null || !near(a,b) || a.distance > b.distance+.001 ||
                !options.permits(a.id,b.id)) { suppressed++; continue }
            val close=gap<=options.thresholdMs
            val state=battles[pair]
            val gapAt=a.gapUtc
            val fresh=before!=null&&gapAt!=null&&frame.utc-gapAt in 0..2500L&&
                gapAt> (old[a.id]?.gapUtc?:Long.MIN_VALUE)&&gapAt>before.utc-200L
            fun emit() {
                events += OvertakeEvent(OvertakeKind.PREDICTION,a.id,b.id,frame.utc,gap=gap,condition=frame.condition)
                predictions++
            }
            if (state == null) {
                battles[pair]=Battle(close&&(before==null||fresh||gapAt==null)); if(close && fresh) emit()
            }
            else if (state.latched) {
                if (gap > options.thresholdMs+max(50,options.thresholdMs/4) && gapAt?.let{frame.utc-it in 0..2500L}==true) {
                    val since=state.apart ?: frame.utc.also { state.apart=it }
                    if (frame.utc-since>=1000) { state.latched=false; state.apart=null }
                } else state.apart=null
            } else if (close && fresh) { state.latched=true; emit() }
        }
        // A short missing/stale timing row must not re-arm a close battle.
        val knownRanks=ranked.associate{it.id to it.rank}
        battles.keys.removeAll{pair->
            val a=knownRanks[pair.first];val b=knownRanks[pair.second]
            a!=null&&b!=null&&a!=b+1
        }
        if (!options.confirmed) return events
        val observed=HashSet<Pair<String,String>>()
        for (a in validCars) for (b in validCars) {
            if (a.id==b.id || !near(a,b) || !options.permits(a.id,b.id)) continue
            val pair=a.id to b.id; observed+=pair
            val direction=sign(a.distance-b.distance)
            val rankValid=rankGroups[a.rank]?.size==1 && rankGroups[b.rank]?.size==1
            fun seed()=Evidence(sign=direction,lastA=a,lastB=b,seen=frame.utc,
                classifiedBehind=if(rankValid) a.rank>b.rank else null,
                behindRank=a.rank.takeIf{rankValid&&a.rank>b.rank})
            val ev=evidence[pair]
            val pa=ev?.lastA;val pb=ev?.lastB
            if(ev==null||pa==null||pb==null||frame.utc-ev.seen>1500||
                abs(a.distance-pa.distance)>.06||abs(b.distance-pb.distance)>.06){
                evidence[pair]=seed();continue
            }
            ev.lastA=a;ev.lastB=b;ev.seen=frame.utc
            // Rank and position may arrive in either order or at separate ticks.
            // Preserve the last unambiguous order across duplicate rank deltas.
            if(ev.physical?.let{frame.utc-it>2500}==true)ev.physical=null
            if(ev.rank?.let{frame.utc-it>2500}==true)ev.rank=null
            if(direction>0 && ev.sign<0 && (ev.classifiedBehind==true||ev.rank!=null))ev.physical=frame.utc
            if(direction<0)ev.physical=null
            if(direction!=0)ev.sign=direction
            if(rankValid){
                val behind=a.rank>b.rank
                if(ev.classifiedBehind==true&&!behind){
                    val prior=ev.behindRank
                    if(prior!=null&&a.rank<prior){ev.rank=frame.utc;ev.from=prior;ev.to=a.rank}
                }
                if(behind){
                    if(ev.classifiedBehind==false){ev.rank=null;ev.physical=null}
                    ev.behindRank=a.rank
                }
                ev.classifiedBehind=behind
            }
            val physical=ev.physical?:continue;val rank=ev.rank?:continue
            if(!rankValid||abs(physical-rank)>2500||direction<=0||a.rank>=b.rank)continue
            val provider=frame.hints.any{it.driver==a.id&&abs(it.utc-physical)<=2500}
            events+=OvertakeEvent(OvertakeKind.CONFIRMED,a.id,b.id,frame.utc,fromRank=ev.from,toRank=ev.to,
                condition=frame.condition,provider=provider)
            confirmations++;if(provider)providerMatches++
            // Both reversals must recur before a legitimate re-pass; duplicate
            // samples or repeated provider counts cannot emit another event.
            ev.physical=null;ev.rank=null
        }
        evidence.keys.retainAll(observed)
        val passed=events.filter{it.kind==OvertakeKind.CONFIRMED}.map{it.driver to it.opponent}.toSet()
        return events.filterNot{it.kind==OvertakeKind.PREDICTION && (it.driver to it.opponent) in passed}
            .sortedByDescending{it.kind==OvertakeKind.CONFIRMED}
    }
}

internal class OvertakeQueue(private val capacity: Int, private val thresholdMs: Int = 200) {
    data class Visible(val id: Long,val event: OvertakeEvent,val since: Long,val durationMs:Int=OvertakeDuration.DEFAULT)
    private val pending=ArrayList<OvertakeEvent>()
    private val active=ArrayList<Visible>()
    private var serial=0L
    var expired=0;private set
    var overflow=0;private set
    fun reset(){pending.clear();active.clear()}
    fun offer(events:List<OvertakeEvent>){
        for(e in events){
            if(active.any{it.event==e}||e in pending)continue
            if(e.kind==OvertakeKind.CONFIRMED)pending.removeAll{
                it.kind==OvertakeKind.PREDICTION&&it.driver==e.driver&&it.opponent==e.opponent}
            pending+=e
        }
        pending.sortWith(compareByDescending<OvertakeEvent>{it.kind==OvertakeKind.CONFIRMED}.thenBy{it.utc})
        while(pending.size>16){pending.removeAt(pending.lastIndex);overflow++}
    }
    fun withdrawPredictions(eligible:List<OvertakeEvent>){
        val count=pending.size
        pending.removeAll{it.kind==OvertakeKind.PREDICTION&&it !in eligible}
        expired+=count-pending.size
    }
    fun advance(media:Long,now:Long,frame:OvertakeFrame?=null,durationMs:Int=OvertakeDuration.DEFAULT):List<Visible>{
        active.removeAll{now-it.since>=it.durationMs}
        val n=pending.size
        pending.removeAll{e->
            media-e.utc !in 0..2000 || (e.kind==OvertakeKind.PREDICTION && frame!=null &&
                !overtakeStillBattling(e,frame,thresholdMs))
        }
        expired+=n-pending.size
        while(active.size<capacity.coerceIn(1,3)&&pending.isNotEmpty())
            active+=Visible(++serial,pending.removeAt(0),now,OvertakeDuration.normalize(durationMs))
        return active.toList()
    }
}

internal fun overtakeStillBattling(e:OvertakeEvent,frame:OvertakeFrame,thresholdMs:Int):Boolean{
    val a=frame.cars.firstOrNull{it.id==e.driver&&it.active}?:return false
    val b=frame.cars.firstOrNull{it.id==e.opponent&&it.active}?:return false
    return a.rank==b.rank+1&&a.gapUtc?.let{frame.utc-it in 0..2500L}==true&&a.gap?.let{it<=thresholdMs}==true&&
        abs(a.distance-b.distance)<=.045&&a.distance<=b.distance+.001
}
