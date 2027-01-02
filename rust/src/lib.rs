use adblock::lists::{FilterSet, ParseOptions};
use adblock::request::Request;
use adblock::Engine;
use jni::objects::{JClass, JString};
use jni::sys::jboolean;
use jni::JNIEnv;
use std::sync::RwLock;

static ENGINE: RwLock<Option<Engine>> = RwLock::new(None);

fn text(env: &mut JNIEnv, s: &JString) -> String {
    env.get_string(s).map(Into::into).unwrap_or_default()
}

/// paths: ملفات الفلاتر، كل ملف في سطر
#[no_mangle]
pub extern "system" fn Java_com_webvault_AdBlock_load(mut env: JNIEnv, _: JClass, paths: JString) -> jboolean {
    let paths = text(&mut env, &paths);
    let mut set = FilterSet::new(false);
    let mut any = false;
    for path in paths.lines() {
        if let Ok(bytes) = std::fs::read(path) {
            let list = String::from_utf8_lossy(&bytes).into_owned();
            // ملفات hosts ليها صيغة مختلفة
            let mut options = ParseOptions::default();
            if list.lines().any(|l| l.starts_with("0.0.0.0 ") || l.starts_with("127.0.0.1 ")) {
                options.format = adblock::lists::FilterFormat::Hosts;
            }
            set.add_filter_list(list, options);
            any = true;
        }
    }
    let engine = if any { Some(Engine::new_with_filter_set(set)) } else { None };
    match ENGINE.write() {
        Ok(mut slot) => {
            *slot = engine;
            slot.is_some() as jboolean
        }
        Err(_) => 0,
    }
}

#[no_mangle]
pub extern "system" fn Java_com_webvault_AdBlock_check(
    mut env: JNIEnv,
    _: JClass,
    url: JString,
    source: JString,
    kind: JString,
) -> jboolean {
    let (url, source, kind) = (text(&mut env, &url), text(&mut env, &source), text(&mut env, &kind));
    let Ok(guard) = ENGINE.read() else { return 0 };
    let Some(engine) = guard.as_ref() else { return 0 };
    let Ok(request) = Request::new(&url, &source, &kind, "get") else { return 0 };
    engine.check_network_request(&request).should_block() as jboolean
}
