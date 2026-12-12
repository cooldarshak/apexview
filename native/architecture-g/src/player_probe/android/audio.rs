//! A matched, bounded clear AAC arm for the isolated replay comparison.
use super::*;

const EOS: u32 = 4;
const PCM_I16: i32 = 1;
const CLOCK_MONOTONIC: i32 = 1;

#[link(name = "mediandk")]
extern "C" {
    fn AMediaCodec_getOutputFormat(codec: Handle) -> Handle;
    fn AMediaCodec_getOutputBuffer(codec: Handle, index: usize, size: *mut usize) -> *mut u8;
    fn AMediaFormat_getInt32(format: Handle, key: *const c_char, value: *mut i32) -> bool;
}

#[link(name = "aaudio")]
extern "C" {
    fn AAudio_createStreamBuilder(builder: *mut Handle) -> i32;
    fn AAudioStreamBuilder_delete(builder: Handle) -> i32;
    fn AAudioStreamBuilder_setSampleRate(builder: Handle, rate: i32);
    fn AAudioStreamBuilder_setChannelCount(builder: Handle, count: i32);
    fn AAudioStreamBuilder_setFormat(builder: Handle, format: i32);
    fn AAudioStreamBuilder_openStream(builder: Handle, stream: *mut Handle) -> i32;
    fn AAudioStream_getFormat(stream: Handle) -> i32;
    fn AAudioStream_getChannelCount(stream: Handle) -> i32;
    fn AAudioStream_getSampleRate(stream: Handle) -> i32;
    fn AAudioStream_requestStart(stream: Handle) -> i32;
    fn AAudioStream_requestStop(stream: Handle) -> i32;
    fn AAudioStream_close(stream: Handle) -> i32;
    fn AAudioStream_write(stream: Handle, pcm: *const c_void, frames: i32, timeout_ns: i64) -> i32;
    fn AAudioStream_getTimestamp(
        stream: Handle, clock: i32, position: *mut i64, timestamp_ns: *mut i64,
    ) -> i32;
    fn AAudioStream_getXRunCount(stream: Handle) -> i32;
}

struct Output(Handle);

impl Drop for Output {
    fn drop(&mut self) {
        if !self.0.is_null() {
            unsafe {
                AAudioStream_requestStop(self.0);
                AAudioStream_close(self.0);
            }
        }
    }
}

impl Output {
    unsafe fn open(rate: i32, channels: i32) -> Result<Self, i64> {
        let mut builder = ptr::null_mut();
        if AAudio_createStreamBuilder(&mut builder) != 0 || builder.is_null() {
            return Err(-11);
        }
        AAudioStreamBuilder_setSampleRate(builder, rate);
        AAudioStreamBuilder_setChannelCount(builder, channels);
        AAudioStreamBuilder_setFormat(builder, PCM_I16);
        let mut stream = ptr::null_mut();
        let result = AAudioStreamBuilder_openStream(builder, &mut stream);
        AAudioStreamBuilder_delete(builder);
        if result != 0 || stream.is_null() {
            return Err(-12);
        }
        let output = Self(stream);
        if AAudioStream_getFormat(stream) != PCM_I16
            || AAudioStream_getSampleRate(stream) != rate
            || AAudioStream_getChannelCount(stream) != channels
        {
            return Err(-13);
        }
        Ok(output)
    }

    unsafe fn stop_and_close(mut self) -> bool {
        let stop = AAudioStream_requestStop(self.0);
        let close = AAudioStream_close(self.0);
        self.0 = ptr::null_mut();
        stop == 0 && close == 0
    }

    unsafe fn timestamp(&self) -> Option<(i64, i64)> {
        let mut frames = 0;
        let mut timestamp = 0;
        (AAudioStream_getTimestamp(self.0, CLOCK_MONOTONIC, &mut frames, &mut timestamp) == 0)
            .then_some((frames, timestamp))
    }
}

unsafe fn decode(fd: i32, length: i64, name: &CStr) -> Result<[i64; 8], i64> {
    if fd < 0 || !(1..=2_000_000).contains(&length) {
        return Err(-1);
    }
    let started = Instant::now();
    let deadline = started + Duration::from_secs(15);
    let raw = AMediaExtractor_new();
    if raw.is_null() {
        return Err(-2);
    }
    let extractor = Extractor(raw);
    if AMediaExtractor_setDataSourceFd(extractor.0, fd, 0, length) != 0
        || AMediaExtractor_getTrackCount(extractor.0) != 1
    {
        return Err(-3);
    }
    let raw = AMediaExtractor_getTrackFormat(extractor.0, 0);
    if raw.is_null() {
        return Err(-4);
    }
    let format = Format(raw);
    let mut mime = ptr::null();
    if !AMediaFormat_getString(format.0, c"mime".as_ptr(), &mut mime)
        || mime.is_null() || CStr::from_ptr(mime) != c"audio/mp4a-latm"
        || AMediaExtractor_selectTrack(extractor.0, 0) != 0
    {
        return Err(-5);
    }
    let raw = AMediaCodec_createCodecByName(name.as_ptr());
    if raw.is_null() {
        return Err(-6);
    }
    let mut codec = Codec(raw, false);
    let mut actual = ptr::null_mut();
    if AMediaCodec_getName(codec.0, &mut actual) != 0 || actual.is_null() {
        return Err(-6);
    }
    let same_codec = CStr::from_ptr(actual) == name;
    AMediaCodec_releaseName(codec.0, actual);
    if !same_codec || AMediaCodec_configure(codec.0, format.0, ptr::null_mut(), ptr::null_mut(), 0) != 0
        || AMediaCodec_start(codec.0) != 0
    {
        return Err(-7);
    }
    codec.1 = true;

    let mut input_ended = false;
    let mut output: Option<Output> = None;
    let mut channels = 0;
    let mut rate = 0;
    let mut written = 0i64;
    let mut first_progress = -1i64;
    let mut last_decoded_pts = -1i64;
    while Instant::now() < deadline {
        if !input_ended {
            let index = AMediaCodec_dequeueInputBuffer(codec.0, 2_000);
            if index >= 0 {
                let pts = AMediaExtractor_getSampleTime(extractor.0);
                let (size, time, flags) = if pts < 0 {
                    input_ended = true;
                    (0, 0, EOS)
                } else {
                    let mut capacity = 0;
                    let buffer = AMediaCodec_getInputBuffer(codec.0, index as usize, &mut capacity);
                    if buffer.is_null() || pts > 10_000_000 || AMediaExtractor_getSampleFlags(extractor.0) & 2 != 0 {
                        return Err(-8);
                    }
                    let size = AMediaExtractor_readSampleData(extractor.0, buffer, capacity);
                    if size <= 0 || size as usize > capacity {
                        return Err(-8);
                    }
                    AMediaExtractor_advance(extractor.0);
                    (size as usize, pts as u64, 0)
                };
                if AMediaCodec_queueInputBuffer(codec.0, index as usize, 0, size, time, flags) != 0 {
                    return Err(-8);
                }
            } else if index != -1 {
                return Err(-8);
            }
        }
        let mut info = Info::default();
        let index = AMediaCodec_dequeueOutputBuffer(codec.0, &mut info, 2_000);
        if index == -2 {
            let raw_format = AMediaCodec_getOutputFormat(codec.0);
            if raw_format.is_null() || output.is_some() {
                return Err(-9);
            }
            let pcm = Format(raw_format);
            let mut encoding = 2; // MediaFormat.ENCODING_PCM_16BIT is the default.
            AMediaFormat_getInt32(pcm.0, c"pcm-encoding".as_ptr(), &mut encoding);
            if encoding != 2 || !AMediaFormat_getInt32(pcm.0, c"sample-rate".as_ptr(), &mut rate)
                || !AMediaFormat_getInt32(pcm.0, c"channel-count".as_ptr(), &mut channels)
                || !(8_000..=48_000).contains(&rate) || !(1..=2).contains(&channels)
            {
                return Err(-10);
            }
            output = Some(Output::open(rate, channels)?);
            continue;
        }
        if index < 0 {
            if index == -1 || index == -3 {
                continue;
            }
            return Err(-9);
        }
        if info.size > 0 && info.flags & 2 == 0 {
            let sink = output.as_ref().ok_or(-10i64)?;
            let mut capacity = 0;
            let buffer = AMediaCodec_getOutputBuffer(codec.0, index as usize, &mut capacity);
            let offset = usize::try_from(info.offset).map_err(|_| -14i64)?;
            let bytes = info.size as usize;
            let frame_bytes = channels as usize * 2;
            if buffer.is_null() || offset.checked_add(bytes).is_none_or(|end| end > capacity)
                || bytes % frame_bytes != 0 || bytes > 64_000
            {
                return Err(-14);
            }
            let frames = (bytes / frame_bytes) as i32;
            let mut consumed = 0;
            while consumed < frames && Instant::now() < deadline {
                let prefill = written == 0;
                let result = AAudioStream_write(
                    sink.0, buffer.add(offset + consumed as usize * frame_bytes).cast(),
                    frames - consumed, if prefill { 0 } else { 20_000_000 },
                );
                if result < 0 || result > frames - consumed || (prefill && result == 0) {
                    return Err(-15);
                }
                if prefill && AAudioStream_requestStart(sink.0) != 0 {
                    return Err(-16);
                }
                consumed += result;
                written += i64::from(result);
                if first_progress < 0 && sink.timestamp().is_some_and(|(count, _)| count > 0) {
                    first_progress = started.elapsed().as_millis() as i64;
                }
            }
            if consumed != frames || info.pts < last_decoded_pts {
                return Err(-17);
            }
            last_decoded_pts = info.pts;
        }
        if AMediaCodec_releaseOutputBuffer(codec.0, index as usize, false) != 0 {
            return Err(-17);
        }
        if info.flags & EOS != 0 {
            let sink = output.as_ref().ok_or(-17i64)?;
            let mut played = 0;
            let drain_deadline = deadline.min(Instant::now() + Duration::from_secs(2));
            while Instant::now() < drain_deadline {
                if let Some((frames, _)) = sink.timestamp() {
                    played = played.max(frames).min(written);
                    if first_progress < 0 && played > 0 {
                        first_progress = started.elapsed().as_millis() as i64;
                    }
                    if played >= written {
                        break;
                    }
                }
                std::thread::sleep(Duration::from_millis(5));
            }
            let xruns = AAudioStream_getXRunCount(sink.0);
            let audio_closed = output.take().ok_or(-19i64)?.stop_and_close();
            let stopped = AMediaCodec_stop(codec.0);
            codec.1 = false;
            let deleted = AMediaCodec_delete(codec.0);
            codec.0 = ptr::null_mut();
            if !audio_closed || stopped != 0 || deleted != 0 {
                return Err(-19);
            }
            return Ok([0, written, played, i64::from(rate), i64::from(channels),
                i64::from(xruns), first_progress, last_decoded_pts]);
        }
    }
    Err(-18)
}

#[no_mangle]
pub extern "system" fn Java_app_grandvisor_PlanA23ReplayProbeActivity_nativeProgrammeAudio(
    mut env: JNIEnv, _class: JClass, fd: jint, length: jlong, codec: JString,
) -> jlongArray {
    let result = std::panic::catch_unwind(std::panic::AssertUnwindSafe(|| {
        let name: String = env.get_string(&codec).map_err(|_| -20i64)?.into();
        let name = CString::new(name).map_err(|_| -20i64)?;
        unsafe { decode(fd, length, &name) }
    })).unwrap_or(Err(-21));
    let values = result.unwrap_or_else(|code| [code, 0, 0, 0, 0, -1, -1, -1]);
    match env.new_long_array(8) {
        Ok(array) if env.set_long_array_region(&array, 0, &values).is_ok() => array.into_raw(),
        _ => ptr::null_mut(),
    }
}
