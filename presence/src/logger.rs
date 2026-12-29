use crate::paths;
use std::fs::OpenOptions;
use std::io::Write;
use std::sync::Mutex;
use std::time::Instant;

static STAGE: Mutex<Option<(&str, Instant)>> = Mutex::new(None);

/// Guarda qué está haciendo el worker en este momento.
pub fn stage(name: &'static str) {
    *STAGE.lock().unwrap_or_else(|e| e.into_inner()) = Some((name, Instant::now()));
}

pub fn current_stage() -> String {
    match *STAGE.lock().unwrap_or_else(|e| e.into_inner()) {
        Some((name, since)) => format!("{name} (hace {:.1}s)", since.elapsed().as_secs_f64()),
        None => "sin iniciar".into(),
    }
}

#[repr(C)]
#[derive(Default)]
struct SystemTime {
    year: u16,
    month: u16,
    day_of_week: u16,
    day: u16,
    hour: u16,
    minute: u16,
    second: u16,
    millis: u16,
}

extern "system" {
    fn GetLocalTime(time: *mut SystemTime);
}

pub fn write(message: &str) {
    let mut now = SystemTime::default();
    unsafe { GetLocalTime(&mut now) };
    let line = format!(
        "[{:04}-{:02}-{:02} {:02}:{:02}:{:02}] [presence] {message}\n",
        now.year, now.month, now.day, now.hour, now.minute, now.second
    );
    if let Ok(mut file) = OpenOptions::new().create(true).append(true).open(paths::data_file("latest.log")) {
        let _ = file.write_all(line.as_bytes());
    }
}
