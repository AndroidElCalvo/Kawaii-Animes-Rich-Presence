mod database;
mod discord;
mod logger;
mod metadata;
mod mpv;
mod paths;

use database::{Episode, History};
use discord::Discord;
use metadata::Titles;
use mpv::Playback;
use serde_json::{json, Value};
use std::ffi::c_void;
use std::panic::{self, AssertUnwindSafe};
use std::sync::atomic::{AtomicBool, AtomicU64, Ordering};
use std::thread;
use std::time::{Duration, Instant, SystemTime, UNIX_EPOCH};

const TICK: Duration = Duration::from_secs(1);
const PAUSE_LIMIT: Duration = Duration::from_secs(300);
const STALL_LIMIT: u64 = 30;

static HEARTBEAT: AtomicU64 = AtomicU64::new(0);
static PIPE_OPEN: AtomicBool = AtomicBool::new(false);
static SHOWN: AtomicBool = AtomicBool::new(false);

/// Ponlo en false cuando ya no necesites el log de cada segundo.
const DIAGNOSTIC: bool = true;

// Va en su propio hilo para que siga escribiendo aunque el worker se quede pegado.
fn diagnostics() {
    loop {
        thread::sleep(TICK);
        logger::write(&format!(
            "DIAG {} | worker: {} | pipe={} presencia={} activada={}",
            mpv::describe(),
            logger::current_stage(),
            PIPE_OPEN.load(Ordering::Relaxed),
            SHOWN.load(Ordering::Relaxed),
            enabled()
        ));
    }
}

fn unix_now() -> u64 {
    SystemTime::now().duration_since(UNIX_EPOCH).unwrap_or_default().as_secs()
}

fn enabled() -> bool {
    !paths::data_file("presence.off").exists()
}

fn clamp_text(text: &str) -> String {
    let mut short: String = text.chars().take(128).collect();
    if short.chars().count() < 2 {
        short.push(' ');
    }
    short
}

fn build_activity(episode: &Episode, title: &str, logo: &str, playback: &Playback) -> (Value, String) {
    let now = unix_now();
    let start = now.saturating_sub(playback.position.max(0.0) as u64);
    let mut timestamps = json!({"start": start * 1000});
    if playback.duration > 0.0 {
        timestamps["end"] = json!((start + playback.duration as u64) * 1000);
    }
    let poster = episode
        .poster
        .as_deref()
        .filter(|p| !p.is_empty())
        .map_or_else(|| "logo".into(), metadata::poster_url);
    let activity = json!({
        "type": 3,
        "details": title,
        "state": format!("Temporada {} | Episodio {}", metadata::season(&episode.anime), episode.number),
        "timestamps": timestamps,
        "assets": {
            "large_image": poster,
            "large_text": title,
            "small_image": logo,
            "small_text": "Kawaii Animes",
        },
        "instance": false,
    });
    let marker = if playback.playing { start / 5 } else { now / 4 };
    (activity, format!("{} {} {marker}", episode.id, playback.playing))
}

fn run_session(history: Option<&History>) {
    let logo = metadata::app_logo();
    let mut discord = Discord::default();
    let mut titles = Titles::default();
    let mut last_played: Option<Instant> = None;
    let mut previous = Instant::now();
    let mut unsaved = 0.0;
    let mut last_episode = String::new();
    let mut last_db_error = String::new();

    loop {
        let (pipe, shown) = discord.state();
        PIPE_OPEN.store(pipe, Ordering::Relaxed);
        SHOWN.store(shown, Ordering::Relaxed);
        logger::stage("esperando");
        thread::sleep(TICK);
        HEARTBEAT.store(unix_now(), Ordering::Relaxed);
        let now = Instant::now();
        let step = now.duration_since(previous).as_secs_f64().min(5.0);
        previous = now;

        logger::stage("leyendo mpv");
        let Some(playback) = mpv::playback() else {
            discord.clear("player closed");
            last_played = None;
            continue;
        };
        logger::stage("leyendo base de datos");
        let episode = match database::current_episode() {
            Ok(Some(episode)) => episode,
            Ok(None) => continue,
            Err(error) => {
                let message = error.to_string();
                if message != last_db_error {
                    logger::write(&format!("Database error: {message}"));
                    last_db_error = message;
                }
                continue;
            }
        };
        last_db_error.clear();

        if episode.id != last_episode {
            logger::write(&format!("Watching {} episode {}", episode.anime, episode.number));
            last_episode = episode.id.clone();
        }

        logger::stage("guardando historial");
        if playback.playing {
            last_played = Some(now);
            if let Some(history) = history {
                if let Err(error) = history.add(&episode, step) {
                    logger::write(&format!("History error: {error}"));
                }
            }
            unsaved += step;
        }
        if unsaved >= 60.0 || (!playback.playing && unsaved > 0.0) {
            if let Some(history) = history {
                let _ = history.export_summary();
            }
            unsaved = 0.0;
        }

        if !enabled() {
            discord.clear("disabled by user");
            continue;
        }
        if last_played.is_none_or(|at| now.duration_since(at) > PAUSE_LIMIT) {
            discord.clear("paused too long");
            continue;
        }

        logger::stage("buscando titulo en AniList");
        let title = clamp_text(&titles.english(&episode.anime));
        let (activity, signature) = build_activity(&episode, &title, &logo, &playback);
        discord.update(activity, signature);
    }
}

fn watchdog() {
    let mut stalled = false;
    loop {
        thread::sleep(Duration::from_secs(10));
        let beat = HEARTBEAT.load(Ordering::Relaxed);
        let late = beat != 0 && unix_now().saturating_sub(beat) > STALL_LIMIT;
        if late != stalled {
            logger::write(if late { "Worker stalled" } else { "Worker recovered" });
            stalled = late;
        }
    }
}

fn worker() {
    let _ = std::fs::create_dir_all(paths::data_dir());
    panic::set_hook(Box::new(|info| logger::write(&format!("Panic: {info}"))));
    loop {
        match mpv::install_hooks() {
            Ok(true) => break,
            Ok(false) => thread::sleep(TICK),
            Err(error) => return logger::write(&error),
        }
    }
    logger::write("Hooked into mpv");
    thread::spawn(watchdog);
    thread::spawn(|| loop {
        thread::sleep(TICK);
        mpv::repair_hooks();
    });
    if DIAGNOSTIC {
        thread::spawn(diagnostics);
    }

    let history = History::open().map_err(|e| logger::write(&format!("History error: {e}"))).ok();
    while panic::catch_unwind(AssertUnwindSafe(|| run_session(history.as_ref()))).is_err() {
        logger::write("Restarting presence worker");
        thread::sleep(TICK);
    }
}

#[no_mangle]
pub extern "system" fn JNI_OnLoad(_vm: *mut c_void, _reserved: *mut c_void) -> i32 {
    thread::spawn(worker);
    0x0001_0008
}
