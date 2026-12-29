use crate::logger;
use serde_json::{json, Value};
use std::fs::{File, OpenOptions};
use std::io::{self, Read, Write};
use std::time::{Duration, Instant};

pub const CLIENT_ID: &str = "1587440345875218494";

const REFRESH: Duration = Duration::from_secs(20);
const OP_HANDSHAKE: u32 = 0;
const OP_FRAME: u32 = 1;
const OP_CLOSE: u32 = 2;

#[derive(Default)]
pub struct Discord {
    pipe: Option<File>,
    signature: String,
    sent_at: Option<Instant>,
    nonce: u64,
    last_error: String,
}

fn send(pipe: &mut File, opcode: u32, body: &Value) -> io::Result<()> {
    let data = body.to_string().into_bytes();
    let mut packet = Vec::with_capacity(data.len() + 8);
    packet.extend(opcode.to_le_bytes());
    packet.extend((data.len() as u32).to_le_bytes());
    packet.extend(data);
    pipe.write_all(&packet)?;

    let mut header = [0u8; 8];
    pipe.read_exact(&mut header)?;
    let length = u32::from_le_bytes([header[4], header[5], header[6], header[7]]) as usize;
    let mut reply = vec![0; length.min(1 << 20)];
    pipe.read_exact(&mut reply)?;
    let text = String::from_utf8_lossy(&reply);
    if u32::from(header[0]) == OP_CLOSE || text.contains("\"evt\":\"ERROR\"") {
        return Err(io::Error::other(text.into_owned()));
    }
    Ok(())
}

fn connect() -> io::Result<File> {
    let mut pipe = (0..10)
        .find_map(|i| OpenOptions::new().read(true).write(true).open(format!(r"\\.\pipe\discord-ipc-{i}")).ok())
        .ok_or_else(|| io::Error::other("Discord is not running"))?;
    send(&mut pipe, OP_HANDSHAKE, &json!({"v": 1, "client_id": CLIENT_ID}))?;
    logger::write("Discord connected");
    Ok(pipe)
}

impl Discord {
    pub fn update(&mut self, activity: Value, signature: String) {
        let fresh = self.sent_at.is_some_and(|at| at.elapsed() < REFRESH);
        if signature == self.signature && fresh {
            return;
        }
        match self.publish(Some(activity)) {
            Ok(()) => {
                if self.signature.is_empty() {
                    logger::write("Presence shown");
                }
                self.signature = signature;
                self.sent_at = Some(Instant::now());
                self.last_error.clear();
            }
            Err(error) => self.fail(error),
        }
    }

    /// (pipe abierto, presencia visible)
    pub fn state(&self) -> (bool, bool) {
        (self.pipe.is_some(), !self.signature.is_empty())
    }

    pub fn clear(&mut self, reason: &str) {
        if self.signature.is_empty() {
            return;
        }
        match self.publish(None) {
            Ok(()) => logger::write(&format!("Presence cleared: {reason}")),
            Err(error) => self.fail(error),
        }
        self.signature.clear();
        self.sent_at = None;
    }

    fn fail(&mut self, error: io::Error) {
        let message = error.to_string();
        if message != self.last_error {
            logger::write(&format!("Discord error: {message}"));
            self.last_error = message;
        }
        self.pipe = None;
        self.signature.clear();
        self.sent_at = None;
    }

    fn publish(&mut self, activity: Option<Value>) -> io::Result<()> {
        if self.pipe.is_none() {
            logger::stage("conectando a Discord");
            self.pipe = Some(connect()?);
        }
        self.nonce += 1;
        logger::stage("enviando a Discord");
        let request = json!({
            "cmd": "SET_ACTIVITY",
            "args": {"pid": std::process::id(), "activity": activity},
            "nonce": self.nonce.to_string(),
        });
        match self.pipe.as_mut() {
            Some(pipe) => send(pipe, OP_FRAME, &request),
            None => Ok(()),
        }
    }
}
