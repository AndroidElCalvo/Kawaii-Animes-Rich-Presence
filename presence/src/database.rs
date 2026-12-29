use crate::paths;
use rusqlite::{Connection, OpenFlags, OptionalExtension};
use std::time::Duration;

const CURRENT_EPISODE: &str = "
with events as (
    select episode_id, user_id, viewed_at as at from ViewedEpisodeEntity
    union all
    select episode_id, user_id, updated_at from WatchProgressEntity
)
select cast(e.episode_id as text), a.name, a.poster, cast(coalesce(w.episode_number, ep.number) as text)
from events e
left join WatchProgressEntity w on w.episode_id = e.episode_id and w.user_id = e.user_id
left join EpisodeEntity ep on ep.id = e.episode_id
left join AnimeEntity a on a.id = coalesce(w.anime_id, ep.anime_id)
order by e.at desc
limit 1
";

pub struct Episode {
    pub id: String,
    pub anime: String,
    pub poster: Option<String>,
    pub number: String,
}

pub fn current_episode() -> rusqlite::Result<Option<Episode>> {
    let db = Connection::open_with_flags(paths::data_file("kawaii.db"), OpenFlags::SQLITE_OPEN_READ_ONLY)?;
    db.busy_timeout(Duration::from_secs(1))?;
    db.query_row(CURRENT_EPISODE, [], |row| {
        Ok(Episode {
            id: row.get::<_, Option<String>>(0)?.unwrap_or_default(),
            anime: row.get::<_, Option<String>>(1)?.unwrap_or_else(|| "Anime desconocido".into()),
            poster: row.get(2)?,
            number: row.get::<_, Option<String>>(3)?.unwrap_or_default(),
        })
    })
    .optional()
}

pub struct History {
    db: Connection,
}

impl History {
    pub fn open() -> rusqlite::Result<Self> {
        let db = Connection::open(paths::data_file("historial.db"))?;
        db.execute(
            "create table if not exists watched(day text, anime text, episode text, seconds real, primary key(day, anime, episode))",
            [],
        )?;
        Ok(Self { db })
    }

    pub fn add(&self, episode: &Episode, seconds: f64) -> rusqlite::Result<()> {
        self.db.execute(
            "insert into watched values(date('now','localtime'), ?1, ?2, ?3) on conflict(day, anime, episode) do update set seconds = seconds + excluded.seconds",
            rusqlite::params![episode.anime, episode.number, seconds],
        )?;
        Ok(())
    }

    pub fn export_summary(&self) -> rusqlite::Result<()> {
        let mut query = self.db.prepare("select day, anime, episode, seconds from watched order by day desc, anime, cast(episode as real)")?;
        let mut rows = query.query([])?;
        let mut text = String::new();
        let mut total = 0.0;
        while let Some(row) = rows.next()? {
            let seconds: f64 = row.get(3)?;
            total += seconds;
            text += &format!(
                "{}  {}  Ep. {}  {:.1} min\r\n",
                row.get::<_, String>(0)?,
                row.get::<_, String>(1)?,
                row.get::<_, String>(2)?,
                seconds / 60.0
            );
        }
        text += &format!("Total: {:.1} min\r\n", total / 60.0);
        let _ = std::fs::write(paths::data_file("resumen.txt"), text);
        Ok(())
    }
}
