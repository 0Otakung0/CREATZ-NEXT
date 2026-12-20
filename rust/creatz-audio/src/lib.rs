//! Rust audio DSP and JNI boundary for CREATZ NEXT.

use jni::objects::{JByteBuffer, JClass, JFloatArray, JObject, JString};
use jni::sys::{jboolean, jfloatArray, jstring, JNI_FALSE, JNI_TRUE};
use jni::JNIEnv;
use std::ptr;

pub const VISUALIZER_BANDS: usize = 32;
const MAX_PROJECT_JSON_BYTES: usize = 4 * 1024 * 1024;

const MAX_LYRICS_BYTES: usize = 1_048_576;

/// Read the Rust-owned project library from the app-private path.
#[no_mangle]
pub extern "system" fn Java_com_creatz_music_RustAudioBridge_nativeLoadProjectFile(
    mut env: JNIEnv,
    _this: JObject,
    path: JString,
) -> jstring {
    let result = (|| -> jni::errors::Result<jstring> {
        let path_value: String = env.get_string(&path)?.into();
        if path_value.is_empty() || path_value.len() > 4096 {
            return Ok(ptr::null_mut());
        }
        let loaded = match creatz_core::load_projects_file(std::path::Path::new(&path_value)) {
            Ok(Some(json)) => json,
            Ok(None) | Err(_) => return Ok(ptr::null_mut()),
        };
        let output = env.new_string(loaded)?;
        Ok(output.into_raw())
    })();
    result.unwrap_or(ptr::null_mut())
}

/// Atomically save normalized project JSON through the Rust core.
#[no_mangle]
pub extern "system" fn Java_com_creatz_music_RustAudioBridge_nativeSaveProjectFile(
    mut env: JNIEnv,
    _this: JObject,
    path: JString,
    input: JString,
) -> jboolean {
    let result = (|| -> jni::errors::Result<bool> {
        let path_value: String = env.get_string(&path)?.into();
        let json: String = env.get_string(&input)?.into();
        if path_value.is_empty() || path_value.len() > 4096 || json.len() > MAX_PROJECT_JSON_BYTES {
            return Ok(false);
        }
        Ok(creatz_core::save_projects_file(std::path::Path::new(&path_value), &json).is_ok())
    })();
    if result.unwrap_or(false) { JNI_TRUE } else { JNI_FALSE }
}

/// Parse LRC lyric timestamps in Rust and return a compact JSON line array.
#[no_mangle]
pub extern "system" fn Java_com_creatz_music_RustAudioBridge_nativeParseLrcLyrics(
    mut env: JNIEnv,
    _this: JObject,
    input: JString,
) -> jstring {
    let result = (|| -> jni::errors::Result<jstring> {
        let content: String = env.get_string(&input)?.into();
        if content.len() > MAX_LYRICS_BYTES {
            return Ok(ptr::null_mut());
        }
        let lines = creatz_core::parse_lrc_lyrics(&content);
        let encoded = match serde_json::to_string(&lines) {
            Ok(value) => value,
            Err(_) => return Ok(ptr::null_mut()),
        };
        let output = env.new_string(encoded)?;
        Ok(output.into_raw())
    })();
    result.unwrap_or(ptr::null_mut())
}

/// Normalize legacy and current project JSON using the Rust domain model.
/// Invalid or oversized input returns null so Kotlin can preserve its fallback path.
#[no_mangle]
pub extern "system" fn Java_com_creatz_music_RustAudioBridge_nativeNormalizeProjectJson(
    mut env: JNIEnv,
    _this: JObject,
    input: JString,
) -> jstring {
    let result = (|| -> jni::errors::Result<jstring> {
        let json: String = env.get_string(&input)?.into();
        if json.len() > MAX_PROJECT_JSON_BYTES {
            return Ok(ptr::null_mut());
        }
        let projects = match creatz_core::import_projects_json(&json) {
            Ok(projects) => projects,
            Err(_) => return Ok(ptr::null_mut()),
        };
        let normalized = match creatz_core::export_projects_json(&projects) {
            Ok(value) => value,
            Err(_) => return Ok(ptr::null_mut()),
        };
        let output = env.new_string(normalized)?;
        Ok(output.into_raw())
    })();
    result.unwrap_or(ptr::null_mut())
}



/// Validate normalized project JSON and return a JSON array of validation messages.
/// Invalid input or oversized payload returns null; a valid project library returns [].
#[no_mangle]
pub extern "system" fn Java_com_creatz_music_RustAudioBridge_nativeValidateProjectJson(
    mut env: JNIEnv,
    _this: JObject,
    input: JString,
) -> jstring {
    let result = (|| -> jni::errors::Result<jstring> {
        let json: String = env.get_string(&input)?.into();
        if json.len() > MAX_PROJECT_JSON_BYTES {
            return Ok(ptr::null_mut());
        }
        let projects = match creatz_core::import_projects_json(&json) {
            Ok(projects) => projects,
            Err(_) => return Ok(ptr::null_mut()),
        };
        let errors = creatz_core::validate_projects(&projects);
        let encoded = match serde_json::to_string(&errors) {
            Ok(value) => value,
            Err(_) => return Ok(ptr::null_mut()),
        };
        let output = env.new_string(encoded)?;
        Ok(output.into_raw())
    })();
    result.unwrap_or(ptr::null_mut())
}



/// Apply an atomic Rust track/demo CRUD operation to a serialized project library.
#[no_mangle]
pub extern "system" fn Java_com_creatz_music_RustAudioBridge_nativeApplyTrackDemoMutation(
    mut env: JNIEnv,
    _this: JObject,
    input: JString,
    operation: JString,
    release_id: JString,
    track_id: JString,
    entity_id: JString,
    entity_json: JString,
) -> jstring {
    let result = (|| -> jni::errors::Result<jstring> {
        let json: String = env.get_string(&input)?.into();
        let operation: String = env.get_string(&operation)?.into();
        let release_id: String = env.get_string(&release_id)?.into();
        let track_id: String = env.get_string(&track_id)?.into();
        let entity_id: String = env.get_string(&entity_id)?.into();
        let entity_json: String = env.get_string(&entity_json)?.into();
        if json.len() > MAX_PROJECT_JSON_BYTES || entity_json.len() > MAX_PROJECT_JSON_BYTES {
            return Ok(ptr::null_mut());
        }
        let updated = match creatz_core::apply_track_demo_mutation(
            &json, &operation, &release_id, &track_id, &entity_id, &entity_json,
        ) {
            Ok(value) => value,
            Err(_) => return Ok(ptr::null_mut()),
        };
        let output = env.new_string(updated)?;
        Ok(output.into_raw())
    })();
    result.unwrap_or(ptr::null_mut())
}

/// Compute 32 time-domain RMS slices. This intentionally does not claim to be FFT frequency bands.
pub fn rms_slices(samples: &[f32], channels: usize) -> [f32; VISUALIZER_BANDS] {
    let mut levels = [0.0_f32; VISUALIZER_BANDS];
    if channels == 0 || samples.is_empty() { return levels; }
    let frames = samples.len() / channels;
    if frames == 0 { return levels; }
    let mut sums = [0.0_f64; VISUALIZER_BANDS];
    let mut counts = [0_u32; VISUALIZER_BANDS];
    for frame in 0..frames {
        let band = (frame * VISUALIZER_BANDS / frames).min(VISUALIZER_BANDS - 1);
        let mut energy = 0.0_f64;
        for channel in 0..channels {
            let raw = samples[frame * channels + channel];
            let sample = if raw.is_finite() { raw.clamp(-1.0, 1.0) as f64 } else { 0.0 };
            energy += sample * sample;
        }
        sums[band] += energy / channels as f64;
        counts[band] += 1;
    }
    for band in 0..VISUALIZER_BANDS {
        if counts[band] > 0 {
            levels[band] = ((sums[band] / counts[band] as f64).sqrt() as f32 * 2.1).clamp(0.0, 1.0);
        }
    }
    levels
}


/// Compute time-domain RMS slices directly from interleaved little-endian PCM bytes.
/// The input is bounded and malformed/incomplete frames are ignored safely.
pub fn rms_slices_pcm_bytes(
    data: &[u8],
    bytes_per_sample: usize,
    channels: usize,
) -> [f32; VISUALIZER_BANDS] {
    let mut levels = [0.0_f32; VISUALIZER_BANDS];
    if !matches!(bytes_per_sample, 2 | 4) || channels == 0 || channels > 8
        || data.len() > 1_048_576
    {
        return levels;
    }

    let Some(frame_bytes) = bytes_per_sample.checked_mul(channels) else {
        return levels;
    };
    let frames = data.len() / frame_bytes;
    if frames == 0 {
        return levels;
    }

    let mut sums = [0.0_f64; VISUALIZER_BANDS];
    let mut counts = [0_u32; VISUALIZER_BANDS];
    for frame in 0..frames {
        let band = (frame * VISUALIZER_BANDS / frames).min(VISUALIZER_BANDS - 1);
        let mut energy = 0.0_f64;
        for channel in 0..channels {
            let offset = frame * frame_bytes + channel * bytes_per_sample;
            let sample = if bytes_per_sample == 2 {
                i16::from_le_bytes([data[offset], data[offset + 1]]) as f32 / 32768.0
            } else {
                let value = f32::from_le_bytes([
                    data[offset], data[offset + 1], data[offset + 2], data[offset + 3],
                ]);
                if value.is_finite() { value.clamp(-1.0, 1.0) } else { 0.0 }
            };
            energy += (sample as f64) * (sample as f64);
        }
        sums[band] += energy / channels as f64;
        counts[band] += 1;
    }

    for band in 0..VISUALIZER_BANDS {
        if counts[band] > 0 {
            levels[band] = ((sums[band] / counts[band] as f64).sqrt() as f32 * 2.1)
                .clamp(0.0, 1.0);
        }
    }
    levels
}

/// Decode a bounded PCM block into mono samples without changing the playback buffer.
fn decode_mono_pcm(data: &[u8], bytes_per_sample: usize, channels: usize) -> Option<Vec<f32>> {
    if !matches!(bytes_per_sample, 2 | 4) || channels == 0 || channels > 8 {
        return None;
    }
    let frame_bytes = bytes_per_sample.checked_mul(channels)?;
    let frames = data.len() / frame_bytes;
    if frames < 64 { return None; }
    let mut mono = Vec::with_capacity(frames);
    for frame in 0..frames {
        let mut sum = 0.0_f32;
        for channel in 0..channels {
            let offset = frame * frame_bytes + channel * bytes_per_sample;
            let sample = if bytes_per_sample == 2 {
                i16::from_le_bytes([data[offset], data[offset + 1]]) as f32 / 32768.0
            } else {
                let raw = f32::from_le_bytes([data[offset], data[offset + 1], data[offset + 2], data[offset + 3]]);
                if raw.is_finite() { raw.clamp(-1.0, 1.0) } else { 0.0 }
            };
            sum += sample;
        }
        mono.push(sum / channels as f32);
    }
    Some(mono)
}

/// Logarithmically spaced center frequencies, from 50 Hz to 90% of Nyquist.
fn visualizer_frequency(band: usize, sample_rate: u32) -> f32 {
    let high = (sample_rate as f32 * 0.45).max(51.0);
    let low = 50.0_f32.min(high * 0.5);
    low * (high / low).powf(band.min(VISUALIZER_BANDS - 1) as f32 / (VISUALIZER_BANDS - 1) as f32)
}

/// Compute 32 logarithmic Goertzel spectral bands from a short PCM block.
/// Output is normalized sinusoidal amplitude, not time-domain RMS slices.
pub fn spectral_bands_pcm_bytes(
    data: &[u8],
    bytes_per_sample: usize,
    channels: usize,
    sample_rate: u32,
) -> [f32; VISUALIZER_BANDS] {
    let mut levels = [0.0_f32; VISUALIZER_BANDS];
    if sample_rate < 8_000 || data.len() > 1_048_576 { return levels; }
    let Some(mut samples) = decode_mono_pcm(data, bytes_per_sample, channels) else { return levels; };
    let n = samples.len();
    if n < 64 { return levels; }

    // Apply the Hann window once per PCM block, not once for every spectral band.
    // This removes 31 redundant cosine passes while keeping the same Goertzel input.
    let mut window_sum = 0.0_f32;
    for (index, sample) in samples.iter_mut().enumerate() {
        let window = 0.5 - 0.5 * (2.0 * std::f32::consts::PI * index as f32 / (n - 1) as f32).cos();
        *sample *= window;
        window_sum += window;
    }
    if window_sum <= 0.0 { return levels; }

    for band in 0..VISUALIZER_BANDS {
        let frequency = visualizer_frequency(band, sample_rate);
        let omega = 2.0 * std::f32::consts::PI * frequency / sample_rate as f32;
        let coefficient = 2.0 * omega.cos();
        let mut q1 = 0.0_f32;
        let mut q2 = 0.0_f32;
        for sample in &samples {
            let q0 = *sample + coefficient * q1 - q2;
            q2 = q1;
            q1 = q0;
        }
        let power = (q1 * q1 + q2 * q2 - coefficient * q1 * q2).max(0.0);
        levels[band] = (2.0 * power.sqrt() / window_sum).clamp(0.0, 1.0);
    }
    levels
}

#[no_mangle]
pub extern "system" fn Java_com_creatz_music_RustAudioBridge_nativeAnalyzePcmBuffer(
    env: JNIEnv,
    _this: JObject,
    pcm_buffer: JObject,
    bytes_per_sample: i32,
    channels: i32,
    sample_rate: i32,
) -> jfloatArray {
    let result = (|| -> jni::errors::Result<jfloatArray> {
        if !matches!(bytes_per_sample, 2 | 4) || channels <= 0 || channels > 8 {
            return Ok(ptr::null_mut());
        }
        let pcm_buffer = JByteBuffer::from(pcm_buffer);
        let capacity = env.get_direct_buffer_capacity(&pcm_buffer)?;
        if capacity <= 0 || capacity > 1_048_576 {
            return Ok(ptr::null_mut());
        }
        let address = env.get_direct_buffer_address(&pcm_buffer)?;
        if address.is_null() { return Ok(ptr::null_mut()); }
        let bytes = unsafe { std::slice::from_raw_parts(address, capacity as usize) };
        if sample_rate < 8_000 { return Ok(ptr::null_mut()); }
        let levels = spectral_bands_pcm_bytes(bytes, bytes_per_sample as usize, channels as usize, sample_rate as u32);
        let output = env.new_float_array(VISUALIZER_BANDS as i32)?;
        env.set_float_array_region(&output, 0, &levels)?;
        Ok(output.into_raw())
    })();
    result.unwrap_or(ptr::null_mut())
}

/// JNI smoke-test entry point. Kotlin passes a bounded mono/stereo float block and receives 32 RMS slices.
#[no_mangle]
pub extern "system" fn Java_com_creatz_music_RustAudioBridge_nativeAnalyzePcm(
    env: JNIEnv,
    _class: JClass,
    samples: JFloatArray,
    channels: i32,
) -> jfloatArray {
    let result = (|| -> jni::errors::Result<jfloatArray> {
        let len = env.get_array_length(&samples)? as usize;
        if len > 262_144 || channels <= 0 || channels > 8 { return Ok(ptr::null_mut()); }
        let mut pcm = vec![0.0_f32; len];
        env.get_float_array_region(&samples, 0, &mut pcm)?;
        let levels = rms_slices(&pcm, channels as usize);
        let output = env.new_float_array(VISUALIZER_BANDS as i32)?;
        env.set_float_array_region(&output, 0, &levels)?;
        Ok(output.into_raw())
    })();
    result.unwrap_or(ptr::null_mut())
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn silence_produces_zero_levels() {
        assert_eq!(rms_slices(&vec![0.0; 4096], 2), [0.0; VISUALIZER_BANDS]);
    }

    #[test]
    fn constant_signal_is_bounded_and_active() {
        let levels = rms_slices(&vec![0.25; 4096], 2);
        assert!(levels.iter().all(|value| *value > 0.0 && *value <= 1.0));
    }

    #[test]
    fn handles_empty_and_invalid_channel_inputs() {
        assert_eq!(rms_slices(&[], 2), [0.0; VISUALIZER_BANDS]);
        assert_eq!(rms_slices(&[0.5, 0.5], 0), [0.0; VISUALIZER_BANDS]);
    }

    #[test]
    fn spectral_bands_detect_low_and_high_tones_in_different_bands() {
        fn tone_bytes(frequency: f32, sample_rate: u32) -> Vec<u8> {
            (0..4096)
                .flat_map(|i| {
                    let sample = (0.6 * (2.0 * std::f32::consts::PI * frequency * i as f32 / sample_rate as f32).sin() * 32767.0) as i16;
                    sample.to_le_bytes()
                })
                .collect()
        }
        let low_hz = visualizer_frequency(2, 48_000);
        let high_hz = visualizer_frequency(27, 48_000);
        let low = spectral_bands_pcm_bytes(&tone_bytes(low_hz, 48_000), 2, 1, 48_000);
        let high = spectral_bands_pcm_bytes(&tone_bytes(high_hz, 48_000), 2, 1, 48_000);
        let low_peak = low.iter().enumerate().max_by(|a, b| a.1.total_cmp(b.1)).unwrap().0;
        let high_peak = high.iter().enumerate().max_by(|a, b| a.1.total_cmp(b.1)).unwrap().0;
        assert!(low_peak < high_peak, "low peak {low_peak}, high peak {high_peak}");
        assert!(low[2] > 0.1 && high[27] > 0.1);
    }

    #[test]
    fn spectral_bands_reject_invalid_sample_rates_and_silence() {
        let silence = vec![0_u8; 4096];
        assert_eq!(spectral_bands_pcm_bytes(&silence, 2, 1, 48_000), [0.0; VISUALIZER_BANDS]);
        assert_eq!(spectral_bands_pcm_bytes(&silence, 2, 1, 4_000), [0.0; VISUALIZER_BANDS]);
    }

    #[test]
    fn pcm16_bytes_produce_active_rms_slices() {
        let samples = vec![0x00, 0x20, 0x00, 0x20];
        let levels = rms_slices_pcm_bytes(&samples, 2, 1);
        assert!(levels.iter().any(|value| *value > 0.0));
    }

    #[test]
    fn pcm_float_bytes_handle_nan_and_invalid_formats() {
        let mut samples = Vec::new();
        samples.extend_from_slice(&f32::NAN.to_le_bytes());
        samples.extend_from_slice(&0.5_f32.to_le_bytes());
        assert!(rms_slices_pcm_bytes(&samples, 4, 1).iter().all(|v| v.is_finite()));
        assert_eq!(rms_slices_pcm_bytes(&samples, 3, 1), [0.0; VISUALIZER_BANDS]);
    }

    #[test]
    fn spectral_bands_reject_invalid_pcm_layouts_and_oversized_blocks() {
        let pcm = vec![0x20_u8; 4096];
        assert_eq!(spectral_bands_pcm_bytes(&pcm, 3, 1, 48_000), [0.0; VISUALIZER_BANDS]);
        assert_eq!(spectral_bands_pcm_bytes(&pcm, 2, 0, 48_000), [0.0; VISUALIZER_BANDS]);
        assert_eq!(spectral_bands_pcm_bytes(&pcm, 2, 9, 48_000), [0.0; VISUALIZER_BANDS]);
        assert_eq!(spectral_bands_pcm_bytes(&pcm, 2, 1, 0), [0.0; VISUALIZER_BANDS]);

        let oversized = vec![0_u8; 1_048_577];
        assert_eq!(spectral_bands_pcm_bytes(&oversized, 2, 1, 48_000), [0.0; VISUALIZER_BANDS]);
    }

    #[test]
    fn spectral_bands_ignore_non_finite_float_samples() {
        let mut pcm = Vec::with_capacity(4096 * 4);
        for index in 0..4096 {
            let sample = if index % 13 == 0 {
                f32::NAN
            } else {
                0.55 * (2.0 * std::f32::consts::PI * 440.0 * index as f32 / 48_000.0).sin()
            };
            pcm.extend_from_slice(&sample.to_le_bytes());
        }

        let levels = spectral_bands_pcm_bytes(&pcm, 4, 1, 48_000);
        assert!(levels.iter().all(|value| value.is_finite() && (0.0..=1.0).contains(value)));
        assert!(levels.iter().any(|value| *value > 0.05));
    }

    #[test]
    fn rejects_nan_by_clamping_behavior() {
        let levels = rms_slices(&[f32::NAN, 0.5, 0.5, 0.5], 1);
        assert!(levels.iter().all(|value| value.is_finite()));
    }
}
