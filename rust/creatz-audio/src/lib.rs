//! Rust audio DSP and JNI boundary for CREATZ NEXT.

use jni::objects::{JByteBuffer, JClass, JFloatArray, JObject, JString};
use jni::sys::{jfloatArray, jstring};
use jni::JNIEnv;
use std::ptr;

pub const VISUALIZER_BANDS: usize = 32;
const MAX_PROJECT_JSON_BYTES: usize = 4 * 1024 * 1024;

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


/// Apply a validated release CRUD operation and return a JSON result envelope.\n#[no_mangle]\npub extern "system" fn Java_com_creatz_music_RustAudioBridge_nativeApplyProjectOperation(\n    mut env: JNIEnv,\n    _this: JObject,\n    projects_input: JString,\n    operation_input: JString,\n    target_id_input: JString,\n    release_input: JString,\n) -> jstring {\n    let result = (|| -> jni::errors::Result<jstring> {\n        let projects_json: String = env.get_string(&projects_input)?.into();\n        let operation: String = env.get_string(&operation_input)?.into();\n        let target_id: String = env.get_string(&target_id_input)?.into();\n        let release_json: String = env.get_string(&release_input)?.into();\n        if projects_json.len() > MAX_PROJECT_JSON_BYTES || release_json.len() > MAX_PROJECT_JSON_BYTES {\n            return Ok(ptr::null_mut());\n        }\n        let mut projects = match creatz_core::import_projects_json(&projects_json) {\n            Ok(value) => value, Err(_) => return Ok(ptr::null_mut()),\n        };\n        let operation_result: Result<(), Vec<String>> = match operation.as_str() {\n            "add" => {\n                let mut release = match creatz_core::import_projects_json(&format!("[{}]", release_json)) {\n                    Ok(mut value) if value.len() == 1 => value.remove(0),\n                    _ => return Ok(ptr::null_mut()),\n                };\n                if release.id.trim().is_empty() {\n                    return Ok(ptr::null_mut());\n                }\n                creatz_core::add_release(&mut projects, release)\n            }\n            "update" => {\n                let mut release = match creatz_core::import_projects_json(&format!("[{}]", release_json)) {\n                    Ok(mut value) if value.len() == 1 => value.remove(0),\n                    _ => return Ok(ptr::null_mut()),\n                };\n                if release.id != target_id {\n                    return Ok(ptr::null_mut());\n                }\n                creatz_core::update_release(&mut projects, release)\n            }\n            "delete" => {\n                if creatz_core::remove_release(&mut projects, &target_id) { Ok(()) }\n                else { Err(vec!["Release to delete was not found.".into()]) }\n            }\n            _ => return Ok(ptr::null_mut()),\n        };\n        let envelope = match operation_result {\n            Ok(()) => serde_json::json!({"ok": true, "projects": projects}),\n            Err(errors) => serde_json::json!({"ok": false, "errors": errors}),\n        };\n        let encoded = match serde_json::to_string(&envelope) {\n            Ok(value) if value.len() <= MAX_PROJECT_JSON_BYTES => value,\n            _ => return Ok(ptr::null_mut()),\n        };\n        let output = env.new_string(encoded)?;\n        Ok(output.into_raw())\n    })();\n    result.unwrap_or(ptr::null_mut())\n}\n\n/// Compute 32 time-domain RMS slices. This intentionally does not claim to be FFT frequency bands.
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


/// Analyze a direct PCM ByteBuffer without copying its samples into a Java float array.
/// bytes_per_sample is 2 for signed PCM16LE or 4 for PCM float32LE.
pub fn rms_slices_pcm_bytes(data: &[u8], bytes_per_sample: usize, channels: usize) -> [f32; VISUALIZER_BANDS] {
    let mut levels = [0.0_f32; VISUALIZER_BANDS];
    if !matches!(bytes_per_sample, 2 | 4) || channels == 0 || channels > 8 {
        return levels;
    }
    let frame_bytes = bytes_per_sample * channels;
    let frames = data.len() / frame_bytes;
    if frames == 0 { return levels; }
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
                let raw = f32::from_le_bytes([data[offset], data[offset + 1], data[offset + 2], data[offset + 3]]);
                if raw.is_finite() { raw.clamp(-1.0, 1.0) } else { 0.0 }
            };
            energy += (sample as f64) * (sample as f64);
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

#[no_mangle]
pub extern "system" fn Java_com_creatz_music_RustAudioBridge_nativeAnalyzePcmBuffer(
    mut env: JNIEnv,
    _this: JObject,
    pcm_buffer: JObject,
    bytes_per_sample: i32,
    channels: i32,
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
        let levels = rms_slices_pcm_bytes(bytes, bytes_per_sample as usize, channels as usize);
        let output = env.new_float_array(VISUALIZER_BANDS as i32)?;
        env.set_float_array_region(&output, 0, &levels)?;
        Ok(output.into_raw())
    })();
    result.unwrap_or(ptr::null_mut())
}

/// JNI smoke-test entry point. Kotlin passes a bounded mono/stereo float block and receives 32 RMS slices.
#[no_mangle]
pub extern "system" fn Java_com_creatz_music_RustAudioBridge_nativeAnalyzePcm(
    mut env: JNIEnv,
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
    fn rejects_nan_by_clamping_behavior() {
        let levels = rms_slices(&[f32::NAN, 0.5, 0.5, 0.5], 1);
        assert!(levels.iter().all(|value| value.is_finite()));
    }
}
