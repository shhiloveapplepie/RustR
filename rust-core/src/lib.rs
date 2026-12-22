use jni::objects::JClass;
use jni::sys::{jboolean, jint, jstring, JNI_FALSE, JNI_TRUE};
use jni::JNIEnv;

#[no_mangle]
pub extern "system" fn Java_com_rustr_recorder_NativeBridge_engineVersion(
    mut env: JNIEnv,
    _class: JClass,
) -> jstring {
    env.new_string(format!("Rust core v{}", env!("CARGO_PKG_VERSION")))
        .expect("could not allocate Java string")
        .into_raw()
}

#[no_mangle]
pub extern "system" fn Java_com_rustr_recorder_NativeBridge_validateRecordingConfig(
    _env: JNIEnv,
    _class: JClass,
    width: jint,
    height: jint,
    fps: jint,
    bitrate: jint,
) -> jboolean {
    let valid = width > 0 && height > 0
        && (1..=120).contains(&fps)
        && (500_000..=100_000_000).contains(&bitrate);
    if valid { JNI_TRUE } else { JNI_FALSE }
}
