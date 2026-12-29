use crate::discord::CLIENT_ID;
use serde_json::{json, Value};
use std::collections::HashMap;
use std::time::{Duration, Instant};

const RETRY: Duration = Duration::from_secs(300);

fn http() -> ureq::Agent {
    ureq::AgentBuilder::new().timeout(Duration::from_secs(5)).user_agent("KawaiiPresence/1.0").build()
}

pub fn app_logo() -> String {
    http()
        .get(&format!("https://discord.com/api/v10/applications/{CLIENT_ID}/rpc"))
        .call()
        .ok()
        .and_then(|r| r.into_json::<Value>().ok())
        .and_then(|j| j["icon"].as_str().map(|icon| format!("https://cdn.discordapp.com/app-icons/{CLIENT_ID}/{icon}.png?size=512")))
        .unwrap_or_else(|| "logo".into())
}

#[derive(Default)]
pub struct Titles {
    cache: HashMap<String, (String, Option<Instant>)>,
}

impl Titles {
    pub fn english(&mut self, anime: &str) -> String {
        if let Some((title, expires)) = self.cache.get(anime) {
            if expires.is_none_or(|at| Instant::now() < at) {
                return title.clone();
            }
        }
        let query = json!({
            "query": "query ($search: String) { Media(search: $search, type: ANIME) { title { english } } }",
            "variables": {"search": anime},
        });
        let reply = http()
            .post("https://graphql.anilist.co")
            .send_json(query)
            .ok()
            .and_then(|r| r.into_json::<Value>().ok());
        let expires = reply.is_none().then(|| Instant::now() + RETRY);
        let title = reply
            .and_then(|j| j["data"]["Media"]["title"]["english"].as_str().map(String::from))
            .unwrap_or_else(|| anime.to_string());
        self.cache.insert(anime.to_string(), (title.clone(), expires));
        title
    }
}

pub fn poster_url(poster: &str) -> String {
    let source = if poster.starts_with("http") {
        poster.to_string()
    } else {
        format!("https://image.tmdb.org/t/p/w500{poster}")
    };
    let encoded: String = source
        .bytes()
        .map(|b| match b {
            b'A'..=b'Z' | b'a'..=b'z' | b'0'..=b'9' | b'-' | b'_' | b'.' | b'~' => (b as char).to_string(),
            _ => format!("%{b:02X}"),
        })
        .collect();
    format!("https://wsrv.nl/?url={encoded}&w=512&h=512&fit=contain&cbg=00000000&output=png")
}

pub fn season(anime: &str) -> u32 {
    let words: Vec<String> = anime.to_lowercase().split_whitespace().map(String::from).collect();
    let number = |w: &str| w.trim_matches(|c: char| !c.is_ascii_digit()).parse::<u32>().ok();
    words
        .windows(2)
        .find_map(|pair| {
            if pair[0].ends_with("season") {
                number(&pair[1])
            } else if pair[1].starts_with("season") && ["st", "nd", "rd", "th"].iter().any(|s| pair[0].ends_with(s)) {
                number(&pair[0])
            } else {
                None
            }
        })
        .unwrap_or(1)
}
