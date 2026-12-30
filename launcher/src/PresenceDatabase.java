import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;

/** Lee kawaii.db (de la propia app) y lleva historial.db, por JDBC puro (sqlite-jdbc ya esta en el classpath de la app). */
final class PresenceDatabase {

    static final class Episode {
        final String id;
        final String anime;
        final String poster;
        final String number;

        Episode(String id, String anime, String poster, String number) {
            this.id = id;
            this.anime = anime;
            this.poster = poster;
            this.number = number;
        }
    }

    private static final String CURRENT_EPISODE =
        "with events as (\n"
        + "    select episode_id, user_id, viewed_at as at from ViewedEpisodeEntity\n"
        + "    union all\n"
        + "    select episode_id, user_id, updated_at from WatchProgressEntity\n"
        + ")\n"
        + "select cast(e.episode_id as text), a.name, a.poster, cast(coalesce(w.episode_number, ep.number) as text)\n"
        + "from events e\n"
        + "left join WatchProgressEntity w on w.episode_id = e.episode_id and w.user_id = e.user_id\n"
        + "left join EpisodeEntity ep on ep.id = e.episode_id\n"
        + "left join AnimeEntity a on a.id = coalesce(w.anime_id, ep.anime_id)\n"
        + "order by e.at desc\n"
        + "limit 1";

    static Episode currentEpisode() throws SQLException {
        String url = "jdbc:sqlite:file:" + AppLog.DATA_DIR.resolve("kawaii.db").toAbsolutePath() + "?mode=ro";
        try (Connection db = DriverManager.getConnection(url);
             Statement st = db.createStatement();
             ResultSet rs = st.executeQuery(CURRENT_EPISODE)) {
            if (!rs.next()) {
                return null;
            }
            String id = rs.getString(1);
            String anime = rs.getString(2);
            String number = rs.getString(4);
            return new Episode(
                id == null ? "" : id,
                anime == null ? "Anime desconocido" : anime,
                rs.getString(3),
                number == null ? "" : number);
        }
    }

    /** Episodio que muestra el reproductor; el poster se busca por el nombre del anime. */
    static Episode playing(Episode saved, String anime, int number) {
        String poster = saved != null && saved.anime.equals(anime) ? saved.poster : null;
        if (poster == null) {
            String url = "jdbc:sqlite:file:" + AppLog.DATA_DIR.resolve("kawaii.db").toAbsolutePath() + "?mode=ro";
            try (Connection db = DriverManager.getConnection(url);
                 PreparedStatement ps = db.prepareStatement("select poster from AnimeEntity where name = ? limit 1")) {
                ps.setString(1, anime);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        poster = rs.getString(1);
                    }
                }
            } catch (SQLException ignored) {
            }
        }
        return new Episode(anime + "#" + number, anime, poster, String.valueOf(number));
    }

    private final Connection history;

    PresenceDatabase() throws SQLException {
        String url = "jdbc:sqlite:" + AppLog.DATA_DIR.resolve("historial.db").toAbsolutePath();
        history = DriverManager.getConnection(url);
        try (Statement st = history.createStatement()) {
            st.execute("create table if not exists watched(day text, anime text, episode text, seconds real, "
                + "primary key(day, anime, episode))");
        }
    }

    void add(Episode episode, double seconds) throws SQLException {
        try (PreparedStatement ps = history.prepareStatement(
                "insert into watched values(date('now','localtime'), ?, ?, ?) "
                + "on conflict(day, anime, episode) do update set seconds = seconds + excluded.seconds")) {
            ps.setString(1, episode.anime);
            ps.setString(2, episode.number);
            ps.setDouble(3, seconds);
            ps.executeUpdate();
        }
    }

    void exportSummary() {
        StringBuilder text = new StringBuilder();
        double total = 0;
        try (Statement st = history.createStatement();
             ResultSet rs = st.executeQuery(
                 "select day, anime, episode, seconds from watched order by day desc, anime, cast(episode as real)")) {
            while (rs.next()) {
                double seconds = rs.getDouble(4);
                total += seconds;
                text.append(String.format("%s  %s  Ep. %s  %.1f min\r\n",
                    rs.getString(1), rs.getString(2), rs.getString(3), seconds / 60.0));
            }
        } catch (SQLException error) {
            return;
        }
        text.append(String.format("Total: %.1f min\r\n", total / 60.0));
        try {
            Files.write(AppLog.DATA_DIR.resolve("resumen.txt"), text.toString().getBytes(StandardCharsets.UTF_8));
        } catch (IOException ignored) {
        }
    }
}
