use minhook::MinHook;
use std::ffi::{c_char, c_void, CStr};
use std::sync::{Mutex, MutexGuard, OnceLock, TryLockError};
use std::time::{Duration, Instant};

type Handle = *mut c_void;
type Create = unsafe extern "C" fn() -> Handle;
type WaitEvent = unsafe extern "C" fn(Handle, f64) -> *mut c_void;
type Destroy = unsafe extern "C" fn(Handle);
type GetProperty = unsafe extern "C" fn(Handle, *const c_char, i32, *mut c_void) -> i32;
type GetString = unsafe extern "C" fn(Handle, *const c_char) -> *mut c_char;
type Free = unsafe extern "C" fn(*mut c_void);

const SAMPLE: Duration = Duration::from_millis(500);
const STALE: Duration = Duration::from_secs(5);

struct Player {
    key: usize,
    checked: Instant,
    seen: Instant,
    called: Instant,
    calls: u64,
    playback: Option<Playback>,
}

struct Registry {
    players: Vec<Player>,
    closing: Vec<usize>,
}

static HOOKS: Mutex<Vec<(String, usize, [u8; 8])>> = Mutex::new(Vec::new());
static REGISTRY: Mutex<Registry> = Mutex::new(Registry { players: Vec::new(), closing: Vec::new() });
static CREATE: OnceLock<Create> = OnceLock::new();
static WAIT_EVENT: OnceLock<WaitEvent> = OnceLock::new();
static DESTROY: OnceLock<Destroy> = OnceLock::new();
static TERMINATE: OnceLock<Destroy> = OnceLock::new();
static GET_PROPERTY: OnceLock<GetProperty> = OnceLock::new();
static GET_STRING: OnceLock<GetString> = OnceLock::new();
static FREE: OnceLock<Free> = OnceLock::new();

extern "system" {
    fn GetModuleHandleA(name: *const u8) -> *mut c_void;
    fn GetModuleHandleExA(flags: u32, name: *const u8, module: *mut *mut c_void) -> i32;
    fn GetProcAddress(module: *mut c_void, name: *const u8) -> *mut c_void;
}

#[derive(Clone, Copy)]
pub struct Playback {
    pub position: f64,
    pub duration: f64,
    pub playing: bool,
}

fn registry() -> MutexGuard<'static, Registry> {
    REGISTRY.lock().unwrap_or_else(|e| e.into_inner())
}

/// Registra la llamada y dice si toca leer las propiedades de este player.
fn due(key: usize) -> bool {
    let mut registry = registry();
    if registry.closing.contains(&key) {
        return false;
    }
    let now = Instant::now();
    match registry.players.iter_mut().find(|p| p.key == key) {
        Some(player) => {
            player.called = now;
            player.calls += 1;
            if now.duration_since(player.checked) < SAMPLE {
                return false;
            }
            player.checked = now;
            true
        }
        None => {
            registry.players.push(Player { key, checked: now, seen: now, called: now, calls: 1, playback: None });
            crate::logger::write(&format!("Player opened {key:#x}"));
            true
        }
    }
}

// Se lee en el mismo hilo de la app y sin el candado tomado, para no bloquear a mpv.
unsafe fn sample(handle: Handle) {
    let key = handle as usize;
    if !due(key) {
        return;
    }
    let playback = snapshot(handle);
    if let Some(player) = registry().players.iter_mut().find(|p| p.key == key) {
        player.seen = Instant::now();
        player.playback = playback;
    }
}

unsafe fn snapshot(handle: Handle) -> Option<Playback> {
    Some(Playback {
        position: read(handle, b"time-pos\0")?.parse().ok()?,
        duration: read(handle, b"duration\0")?.parse().ok()?,
        playing: read(handle, b"pause\0")? == "no",
    })
}

unsafe fn close(handle: Handle, original: &OnceLock<Destroy>) {
    let key = handle as usize;
    let known = {
        let mut registry = registry();
        let known = registry.players.iter().any(|p| p.key == key);
        registry.players.retain(|p| p.key != key);
        registry.closing.push(key);
        known
    };
    if known {
        crate::logger::write(&format!("Player closed {key:#x}"));
    }
    if let Some(destroy) = original.get() {
        destroy(handle);
    }
    let mut registry = registry();
    if let Some(index) = registry.closing.iter().position(|&h| h == key) {
        registry.closing.swap_remove(index);
    }
}

unsafe extern "C" fn on_create() -> Handle {
    let handle = CREATE.get().unwrap()();
    let key = handle as usize;
    // Si mpv reutiliza la dirección de un player que aún se está cerrando, no hay que ignorarlo.
    registry().closing.retain(|&h| h != key);
    crate::logger::write(&format!("mpv_create {key:#x}"));
    handle
}

unsafe extern "C" fn on_wait_event(handle: Handle, timeout: f64) -> *mut c_void {
    sample(handle);
    WAIT_EVENT.get().unwrap()(handle, timeout)
}

unsafe extern "C" fn on_get_property(handle: Handle, name: *const c_char, format: i32, data: *mut c_void) -> i32 {
    sample(handle);
    GET_PROPERTY.get().unwrap()(handle, name, format, data)
}

unsafe extern "C" fn on_destroy(handle: Handle) {
    close(handle, &DESTROY)
}

unsafe extern "C" fn on_terminate(handle: Handle) {
    close(handle, &TERMINATE)
}

unsafe fn symbol(module: *mut c_void, name: &str) -> Result<*mut c_void, String> {
    let address = GetProcAddress(module, format!("{name}\0").as_ptr());
    if address.is_null() {
        Err(format!("libmpv is missing {name}"))
    } else {
        Ok(address)
    }
}

unsafe fn detour<T: Copy>(module: *mut c_void, name: &str, replacement: *mut c_void, original: &OnceLock<T>) -> Result<(), String> {
    let target = symbol(module, name)?;
    let bytes = std::ptr::read_volatile(target as *const [u8; 8]);
    HOOKS.lock().unwrap_or_else(|e| e.into_inner()).push((name.into(), target as usize, bytes));
    let trampoline = MinHook::create_hook(target, replacement).map_err(|e| format!("{name}: {e:?}"))?;
    let _ = original.set(std::mem::transmute_copy::<*mut c_void, T>(&trampoline));
    Ok(())
}

pub fn install_hooks() -> Result<bool, String> {
    unsafe {
        let module = GetModuleHandleA(b"libmpv-2.dll\0".as_ptr());
        if module.is_null() {
            return Ok(false);
        }
        // Fija libmpv: si la app la descargara y volviera a cargar, los ganchos se perderían.
        let mut pinned = std::ptr::null_mut();
        GetModuleHandleExA(1, b"libmpv-2.dll\0".as_ptr(), &mut pinned);
        let _ = GET_STRING.set(std::mem::transmute::<*mut c_void, GetString>(symbol(module, "mpv_get_property_string")?));
        let _ = FREE.set(std::mem::transmute::<*mut c_void, Free>(symbol(module, "mpv_free")?));
        detour(module, "mpv_create", on_create as *mut c_void, &CREATE)?;
        detour(module, "mpv_wait_event", on_wait_event as *mut c_void, &WAIT_EVENT)?;
        detour(module, "mpv_get_property", on_get_property as *mut c_void, &GET_PROPERTY)?;
        detour(module, "mpv_destroy", on_destroy as *mut c_void, &DESTROY)?;
        detour(module, "mpv_terminate_destroy", on_terminate as *mut c_void, &TERMINATE)?;
        MinHook::enable_all_hooks().map_err(|e| format!("{e:?}"))?;
        Ok(true)
    }
}

/// Si una función volvió a tener sus bytes originales, alguien quitó el gancho: se repone.
pub fn repair_hooks() {
    for (name, address, original) in HOOKS.lock().unwrap_or_else(|e| e.into_inner()).iter() {
        let target = *address as *mut c_void;
        unsafe {
            if std::ptr::read_volatile(target as *const [u8; 8]) != *original {
                continue;
            }
            let result = MinHook::disable_hook(target).and_then(|_| MinHook::enable_hook(target));
            crate::logger::write(&format!("Hook perdido en {name}, repuesto: {result:?}"));
        }
    }
}

unsafe fn read(handle: Handle, property: &[u8]) -> Option<String> {
    let raw = GET_STRING.get()?(handle, property.as_ptr().cast());
    if raw.is_null() {
        return None;
    }
    let value = CStr::from_ptr(raw).to_string_lossy().into_owned();
    FREE.get()?(raw.cast());
    Some(value)
}

pub fn playback() -> Option<Playback> {
    let registry = registry();
    let with_data = || registry.players.iter().rev().filter_map(|p| p.playback.map(|b| (p.seen.elapsed() < STALE, b)));
    let fresh = || with_data().filter(|(fresh, _)| *fresh).map(|(_, b)| b);
    fresh()
        .find(|b| b.playing)
        .or_else(|| fresh().next())
        // Si la app dejó de consultar, el player sigue abierto: se toma como pausado.
        .or_else(|| with_data().next().map(|(_, b)| Playback { playing: false, ..b }))
}

/// Estado actual de los players, para el log de diagnóstico. Nunca se queda esperando.
pub fn describe() -> String {
    let registry = match REGISTRY.try_lock() {
        Ok(registry) => registry,
        Err(TryLockError::Poisoned(e)) => e.into_inner(),
        Err(TryLockError::WouldBlock) => return "registro ocupado".into(),
    };
    let players: Vec<String> = registry
        .players
        .iter()
        .map(|p| {
            let data = p.playback.map_or_else(
                || "sin datos".into(),
                |b| format!("pos={:.0}/{:.0} playing={}", b.position, b.duration, b.playing),
            );
            let called = p.called.elapsed().as_secs_f64();
            let seen = p.seen.elapsed().as_secs_f64();
            format!("{:#x} [llamadas={} ultima_llamada={called:.1}s ultima_muestra={seen:.1}s {data}]", p.key, p.calls)
        })
        .collect();
    format!("players: {} {} | cerrando: {:x?}", players.len(), players.join(", "), registry.closing)
}
