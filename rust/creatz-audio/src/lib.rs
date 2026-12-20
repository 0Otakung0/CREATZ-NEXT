//! Rust audio DSP and JNI boundary for CREATZ NEXT.

use jni::objects::{JClass, JFloatArray};
use jni::sys::jfloatArray;
use jni::JNIEnv;
use std::ptr;

pub const VISUALIZER_BANDS: usize = 32;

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
    fn rejects_nan_by_clamping_behavior() {
        let levels = rms_slices(&[f32::NAN, 0.5, 0.5, 0.5], 1);
        assert!(levels.iter().all(|value| value.is_finite()));
    }
}
