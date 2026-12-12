//! Shared bounded video-only NDK comparison. HTTP is restricted to the isolated loopback fixture.
#[cfg(target_os = "android")]
mod android {
    #[cfg(feature = "programme-audio-probe")]
    mod audio;
    use jni::{
        objects::{JClass, JObject, JString},
        sys::{jint, jlong, jlongArray},
        JNIEnv,
    };
    use std::{
        ffi::{c_char, c_int, c_long, c_void, CStr, CString},
        fs::OpenOptions,
        io::Write,
        ptr,
        time::{Duration, Instant},
    };
    type Handle = *mut c_void;
    #[repr(C)]
    #[derive(Default)]
    struct Info {
        offset: i32,
        size: i32,
        pts: i64,
        flags: u32,
    }
    #[link(name = "mediandk")]
    extern "C" {
        fn AMediaExtractor_new() -> Handle;
        fn AMediaExtractor_delete(h: Handle) -> i32;
        fn AMediaExtractor_setDataSource(h: Handle, location: *const c_char) -> i32;
        fn AMediaExtractor_setDataSourceFd(h: Handle, fd: c_int, offset: i64, size: i64) -> i32;
        fn AMediaExtractor_getTrackCount(h: Handle) -> usize;
        fn AMediaExtractor_getTrackFormat(h: Handle, i: usize) -> Handle;
        fn AMediaExtractor_selectTrack(h: Handle, i: usize) -> i32;
        fn AMediaExtractor_readSampleData(h: Handle, buf: *mut u8, size: usize) -> isize;
        fn AMediaExtractor_getSampleFlags(h: Handle) -> u32;
        fn AMediaExtractor_getSampleTime(h: Handle) -> i64;
        fn AMediaExtractor_advance(h: Handle) -> bool;
        fn AMediaExtractor_seekTo(h: Handle, seek_pos_us: i64, mode: c_int) -> i32;
        fn AMediaFormat_delete(h: Handle) -> i32;
        fn AMediaFormat_getString(h: Handle, key: *const c_char, out: *mut *const c_char) -> bool;
        fn AMediaCodec_createCodecByName(name: *const c_char) -> Handle;
        fn AMediaCodec_getName(h: Handle, name: *mut *mut c_char) -> i32;
        fn AMediaCodec_releaseName(h: Handle, name: *mut c_char);
        fn AMediaCodec_configure(
            h: Handle,
            format: Handle,
            window: Handle,
            crypto: Handle,
            flags: u32,
        ) -> i32;
        fn AMediaCodec_start(h: Handle) -> i32;
        fn AMediaCodec_stop(h: Handle) -> i32;
        fn AMediaCodec_flush(h: Handle) -> i32;
        fn AMediaCodec_delete(h: Handle) -> i32;
        fn AMediaCodec_dequeueInputBuffer(h: Handle, timeout: i64) -> isize;
        fn AMediaCodec_getInputBuffer(h: Handle, i: usize, size: *mut usize) -> *mut u8;
        fn AMediaCodec_queueInputBuffer(
            h: Handle,
            i: usize,
            offset: c_long,
            size: usize,
            pts: u64,
            flags: u32,
        ) -> i32;
        fn AMediaCodec_dequeueOutputBuffer(h: Handle, info: *mut Info, timeout: i64) -> isize;
        fn AMediaCodec_releaseOutputBuffer(h: Handle, i: usize, render: bool) -> i32;
    }
    #[link(name = "android")]
    extern "C" {
        fn ANativeWindow_fromSurface(
            env: *mut jni::sys::JNIEnv,
            surface: jni::sys::jobject,
        ) -> Handle;
        fn ANativeWindow_release(h: Handle);
    }
    struct Extractor(Handle);
    impl Drop for Extractor {
        fn drop(&mut self) {
            unsafe {
                AMediaExtractor_delete(self.0);
            }
        }
    }
    struct Format(Handle);
    impl Drop for Format {
        fn drop(&mut self) {
            unsafe {
                AMediaFormat_delete(self.0);
            }
        }
    }
    struct Window(Handle);
    impl Drop for Window {
        fn drop(&mut self) {
            unsafe {
                ANativeWindow_release(self.0);
            }
        }
    }
    struct Codec(Handle, bool);
    impl Drop for Codec {
        fn drop(&mut self) {
            unsafe {
                if self.1 {
                    AMediaCodec_stop(self.0);
                }
                if !self.0.is_null() {
                    AMediaCodec_delete(self.0);
                }
            }
        }
    }

    #[derive(Clone, Copy)]
    struct SeekStep {
        trigger_us: i64,
        target_us: i64,
    }

    struct SeekScript {
        steps: [SeekStep; 2],
        applied: usize,
        pending: Option<Instant>,
        elapsed_ms: [i64; 2],
        first_pts_us: [i64; 2],
    }

    impl SeekScript {
        fn new(duration_us: i64) -> Result<Self, i64> {
            if !(2_000_000..=10_000_000).contains(&duration_us) {
                return Err(-25);
            }
            let forward = duration_us * 3 / 5;
            Ok(Self {
                steps: [
                    SeekStep { trigger_us: duration_us / 5, target_us: forward },
                    SeekStep { trigger_us: forward + duration_us / 8, target_us: duration_us / 4 },
                ],
                applied: 0,
                pending: None,
                elapsed_ms: [-1; 2],
                first_pts_us: [-1; 2],
            })
        }
    }

    struct Input<'a> {
        fd: i32,
        length: i64,
        replay_sample: bool,
        loopback: Option<&'a CStr>,
    }

    enum ProbeMode<'a> {
        Pilot,
        Replay,
        Seek(i64),
        Cutover(i64),
        Loopback(JString<'a>),
    }

    // Only the bundled fixture is supplied by the isolated app. Refuse other
    // track layouts, encrypted samples, out-of-range PTS and oversized input.
    unsafe fn run(
        input: Input<'_>,
        window: &Window,
        name: &CStr,
        stage: &impl Fn(&str),
        mut script: Option<SeekScript>,
        cutover_us: Option<i64>,
        mut programme_clock: Option<&mut dyn FnMut(i64) -> Result<(), i64>>,
    ) -> Result<[i64; 8], i64> {
        let Input { fd, length, replay_sample, loopback } = input;
        let started = Instant::now();
        if fd < 0 || !(1..=if replay_sample {32_000_000} else {2_000_000}).contains(&length) {
            return Err(-1);
        }
        stage("NATIVE_EXTRACTOR_OPEN");
        let raw = AMediaExtractor_new();
        if raw.is_null() {
            return Err(-2);
        }
        let ex = Extractor(raw);
        let opened = if let Some(location) = loopback {
            AMediaExtractor_setDataSource(ex.0, location.as_ptr())
        } else {
            AMediaExtractor_setDataSourceFd(ex.0, fd, 0, length)
        };
        let expected_tracks = if programme_clock.is_some() { 2 } else { 1 };
        if opened != 0 || AMediaExtractor_getTrackCount(ex.0) != expected_tracks {
            return Err(-3);
        }
        let raw = AMediaExtractor_getTrackFormat(ex.0, 0);
        if raw.is_null() {
            return Err(-4);
        }
        let format = Format(raw);
        let mut mime = ptr::null();
        if !AMediaFormat_getString(format.0, c"mime".as_ptr(), &mut mime)
            || mime.is_null()
            || ![c"video/avc", c"video/hevc"].contains(&CStr::from_ptr(mime))
        {
            return Err(-5);
        }
        if AMediaExtractor_selectTrack(ex.0, 0) != 0 {
            return Err(-6);
        }
        stage("NATIVE_CODEC_CREATE");
        let raw = AMediaCodec_createCodecByName(name.as_ptr());
        if raw.is_null() {
            return Err(-7);
        }
        let mut codec = Codec(raw, false);
        // The Java arm filters the selected decoder by exact hardware name.
        // Verify the native created decoder rather than reporting the request
        // as observed; aliases with different returned names stay unqualified.
        let mut actual_name = ptr::null_mut();
        if AMediaCodec_getName(codec.0, &mut actual_name) != 0 || actual_name.is_null() {
            return Err(-23);
        }
        let matched = CStr::from_ptr(actual_name) == name;
        AMediaCodec_releaseName(codec.0, actual_name);
        if !matched {
            return Err(-24);
        }
        stage("NATIVE_CODEC_CONFIGURE");
        if AMediaCodec_configure(codec.0, format.0, window.0, ptr::null_mut(), 0) != 0 {
            return Err(-8);
        }
        stage("NATIVE_CODEC_START");
        if AMediaCodec_start(codec.0) != 0 {
            return Err(-8);
        }
        codec.1 = true;
        let mut input_done = false;
        let mut input_origin: Option<i64> = None;
        let mut frames = 0i64;
        let mut first = -1i64;
        let mut clock: Option<(Instant, i64)> = None;
        let mut before_cut = None;
        let mut cut_receipt = [-1i64; 4];
        stage("NATIVE_DECODE");
        while started.elapsed() < Duration::from_secs(15) {
            if !input_done {
                let index = AMediaCodec_dequeueInputBuffer(codec.0, 2_000);
                if index >= 0 {
                    let mut cap = 0;
                    let buf = AMediaCodec_getInputBuffer(codec.0, index as usize, &mut cap);
                    if buf.is_null() || cap == 0 {
                        return Err(-9);
                    }
                    let pts = AMediaExtractor_getSampleTime(ex.0);
                    let (size, time, flags) = if pts < 0 {
                        input_done = true;
                        (0, 0, 4)
                    } else {
                        let relative = if replay_sample && programme_clock.is_none() {
                            pts.saturating_sub(*input_origin.get_or_insert(pts))
                        } else { pts };
                        if !(0..=10_000_000).contains(&relative) || AMediaExtractor_getSampleFlags(ex.0) & 2 != 0 {
                            return Err(-10);
                        }
                        let read = AMediaExtractor_readSampleData(ex.0, buf, cap);
                        if read < 0 || read as usize > cap {
                            return Err(-11);
                        }
                        AMediaExtractor_advance(ex.0);
                        (read as usize, relative as u64, 0)
                    };
                    if AMediaCodec_queueInputBuffer(codec.0, index as usize, 0, size, time, flags)
                        != 0
                    {
                        return Err(-12);
                    }
                } else if index != -1 {
                    return Err(-13);
                }
            }
            let mut info = Info::default();
            let output = AMediaCodec_dequeueOutputBuffer(codec.0, &mut info, 2_000);
            if output >= 0 {
                let awaiting_target = script.as_ref()
                    .filter(|script| script.pending.is_some())
                    .map(|script| script.steps[script.applied - 1].target_us);
                let render = info.size > 0 && info.flags & 2 == 0
                    && awaiting_target.is_none_or(|target| info.pts >= target);
                if render {
                    if let Some(pace_video) = programme_clock.as_mut() {
                        pace_video(info.pts)?;
                    } else {
                        let (base, pts0) = *clock.get_or_insert_with(|| (Instant::now(), info.pts));
                        let delta = info.pts.saturating_sub(pts0);
                        if !(0..=10_000_000).contains(&delta) {
                            return Err(-14);
                        }
                        let due = Duration::from_micros(delta as u64);
                        if let Some(wait) = due.checked_sub(base.elapsed()) {
                            std::thread::sleep(wait);
                        }
                    }
                    if first < 0 {
                        first = started.elapsed().as_millis() as i64;
                        stage("NATIVE_FIRST_FRAME_RELEASE_REQUEST");
                    }
                    frames += 1;
                }
                if AMediaCodec_releaseOutputBuffer(codec.0, output as usize, render) != 0 {
                    return Err(-15);
                }
                if render {
                    if let Some(cut) = cutover_us {
                        let at = Instant::now();
                        if info.pts < cut {
                            before_cut = Some((info.pts, at));
                        } else if cut_receipt[1] < 0 {
                            if let Some((before_pts, before_at)) = before_cut {
                                cut_receipt = [before_pts, info.pts,
                                    at.duration_since(before_at).as_micros() as i64,
                                    started.elapsed().as_millis() as i64];
                            }
                        }
                    }
                    if let Some(script) = script.as_mut() {
                        if let Some(dispatched) = script.pending.take() {
                            let index = script.applied - 1;
                            script.elapsed_ms[index] = dispatched.elapsed().as_millis() as i64;
                            script.first_pts_us[index] = info.pts;
                        }
                        if let Some(step) = script.steps.get(script.applied) {
                            if info.pts >= step.trigger_us {
                                let dispatched = Instant::now();
                                // Flush queued output before repositioning to the preceding sync sample.
                                // Suppress preroll until the requested PTS on the new decode epoch.
                                let absolute = input_origin.unwrap_or(0) + step.target_us;
                                if AMediaCodec_flush(codec.0) != 0
                                    || AMediaExtractor_seekTo(ex.0, absolute, 0) != 0
                                {
                                    return Err(-26);
                                }
                                script.applied += 1;
                                script.pending = Some(dispatched);
                                input_done = false;
                                clock = None;
                                continue;
                            }
                        }
                    }
                }
                if info.flags & 4 != 0 {
                    // Require confirmed synchronous codec stop before next arm.
                    stage("NATIVE_CODEC_STOP");
                    let stopped = AMediaCodec_stop(codec.0);
                    codec.1 = false;
                    if stopped != 0 {
                        return Err(-16);
                    }
                    stage("NATIVE_CODEC_DELETE");
                    let deleted = AMediaCodec_delete(codec.0);
                    codec.0 = ptr::null_mut();
                    if deleted != 0 {
                        return Err(-22);
                    }
                    drop(codec);
                    let mut result = [0, first, frames, started.elapsed().as_millis() as i64, -1, -1, -1, -1];
                    if let Some(script) = script {
                        result[4..6].copy_from_slice(&script.elapsed_ms);
                        result[6..8].copy_from_slice(&script.first_pts_us);
                    } else if cutover_us.is_some() {
                        result[4..8].copy_from_slice(&cut_receipt);
                    }
                    return Ok(result);
                }
            } else if ![-1, -2, -3].contains(&output) {
                return Err(-17);
            }
        }
        Err(-18)
    }

    #[no_mangle]
    pub extern "system" fn Java_app_grandvisor_playerpilot_PilotActivity_nativePlay(
        env: JNIEnv, _class: JClass, fd: jint, length: jlong, surface: JObject,
        codec: JString, log_path: JString,
    ) -> jlongArray {
        play(env, fd, length, surface, codec, log_path, ProbeMode::Pilot)
    }
    #[no_mangle]
    pub extern "system" fn Java_app_grandvisor_PlanA23ReplayProbeActivity_nativePlay(
        env: JNIEnv, _class: JClass, fd: jint, length: jlong, surface: JObject,
        codec: JString, log_path: JString,
    ) -> jlongArray {
        play(env, fd, length, surface, codec, log_path, ProbeMode::Replay)
    }
    #[no_mangle]
    pub extern "system" fn Java_app_grandvisor_PlanA23ReplayProbeActivity_nativeSeek(
        env: JNIEnv, _class: JClass, fd: jint, length: jlong, surface: JObject,
        codec: JString, log_path: JString, duration_us: jlong,
    ) -> jlongArray {
        play(env, fd, length, surface, codec, log_path, ProbeMode::Seek(duration_us))
    }

    #[no_mangle]
    pub extern "system" fn Java_app_grandvisor_PlanA23ReplayProbeActivity_nativeHttp(
        env: JNIEnv, _class: JClass, fd: jint, length: jlong, surface: JObject,
        codec: JString, log_path: JString, url: JString,
    ) -> jlongArray {
        play(env, fd, length, surface, codec, log_path, ProbeMode::Loopback(url))
    }

    #[no_mangle]
    pub extern "system" fn Java_app_grandvisor_PlanA23ReplayProbeActivity_nativeReplayCutover(
        env: JNIEnv, _class: JClass, fd: jint, length: jlong, surface: JObject,
        codec: JString, log_path: JString, cutover_us: jlong,
    ) -> jlongArray {
        play(env, fd, length, surface, codec, log_path, ProbeMode::Cutover(cutover_us))
    }

    fn permitted_loopback(url: &str) -> bool {
        let Some((port, path)) = url.strip_prefix("http://127.0.0.1:")
            .and_then(|rest| rest.split_once('/')) else { return false };
        if port.is_empty() || !port.bytes().all(|byte| byte.is_ascii_digit())
            || !port.parse::<u16>().is_ok_and(|port| port > 0) { return false }
        let Some(token) = path.strip_suffix(".mp4") else { return false };
        token.len() == 36 && token.bytes().enumerate().all(|(index, byte)| {
            if matches!(index, 8 | 13 | 18 | 23) { byte == b'-' }
            else { byte.is_ascii_digit() || (b'a'..=b'f').contains(&byte) }
        })
    }

    fn play(mut env: JNIEnv, fd:jint,length:jlong,surface:JObject,codec:JString,log_path:JString,
            mode:ProbeMode<'_>) -> jlongArray {
        let extended = matches!(mode, ProbeMode::Seek(_) | ProbeMode::Cutover(_));
        let result = std::panic::catch_unwind(std::panic::AssertUnwindSafe(|| {
            let name: String = env.get_string(&codec).map_err(|_| -19i64)?.into();
            let name = CString::new(name).map_err(|_| -19i64)?;
            let path: String = env.get_string(&log_path).map_err(|_| -19i64)?.into();
            let entered = Instant::now();
            let stage = |message: &str| {
                if let Ok(mut file) = OpenOptions::new().append(true).open(&path) {
                    let _ = writeln!(
                        file,
                        "native elapsedMs={} {message}",
                        entered.elapsed().as_millis()
                    );
                    let _ = file.sync_data();
                }
            };
            stage("NATIVE_SURFACE_ACQUIRE");
            let raw = unsafe { ANativeWindow_fromSurface(env.get_raw(), surface.as_raw()) };
            if raw.is_null() {
                return Err(-20);
            }
            let window = Window(raw);
            let replay_sample = !matches!(mode, ProbeMode::Pilot);
            let (script, loopback) = match &mode {
                ProbeMode::Seek(duration_us) => (Some(SeekScript::new(*duration_us)?), None),
                ProbeMode::Loopback(value) => {
                    let value: String = env.get_string(value).map_err(|_| -27i64)?.into();
                    if !permitted_loopback(&value) { return Err(-27); }
                    (None, Some(CString::new(value).map_err(|_| -27i64)?))
                }
                _ => (None, None),
            };
            let cutover_us = match mode {
                ProbeMode::Cutover(pts) if (200_000..=9_000_000).contains(&pts) => Some(pts),
                ProbeMode::Cutover(_) => return Err(-28),
                _ => None,
            };
            let input = Input { fd, length, replay_sample, loopback: loopback.as_deref() };
            unsafe { run(input, &window, &name, &stage, script, cutover_us, None) }
        }))
        .unwrap_or(Err(-21));
        let values = result.unwrap_or_else(|code| [code, -1, 0, -1, -1, -1, -1, -1]);
        let length = if extended { 8 } else { 4 };
        match env.new_long_array(length) {
            Ok(array) if env.set_long_array_region(&array, 0, &values[..length as usize]).is_ok() => array.into_raw(),
            _ => ptr::null_mut(),
        }
    }
}
