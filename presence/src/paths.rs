use std::path::PathBuf;

pub fn data_dir() -> PathBuf {
    PathBuf::from(std::env::var_os("APPDATA").unwrap_or_default()).join("KawaiiAnimes")
}

pub fn data_file(name: &str) -> PathBuf {
    data_dir().join(name)
}
