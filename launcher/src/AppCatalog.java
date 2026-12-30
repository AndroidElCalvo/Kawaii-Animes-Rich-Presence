import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.HashSet;
import java.util.Set;
import java.util.regex.Pattern;

/** Deduce "Temporada N", "Pelicula", etc. de los datos que guarda la propia app en AnimeEntity. */
final class AppCatalog {
    private static final Pattern SECOND_PART =
        Pattern.compile("(?i)\\b(part|cour) ([2-9]|II|III)\\b|\\b(2nd|3rd) (part|cour)\\b");

    static final class Row {
        final long id;
        final String names;
        final String type;
        final Long prequel;

        Row(long id, String names, String type, Long prequel) {
            this.id = id;
            this.names = names;
            this.type = type == null ? "" : type;
            this.prequel = prequel;
        }
    }

    interface Rows {
        Row byId(long id) throws SQLException;
    }

    /** null si la app no tiene datos suficientes; entonces se consulta AniList. */
    static String label(String anime) {
        String url = "jdbc:sqlite:file:" + AppLog.DATA_DIR.resolve("kawaii.db").toAbsolutePath() + "?mode=ro";
        try (Connection db = DriverManager.getConnection(url)) {
            Row row = find(db, "name", anime);
            if (row == null) {
                return null;
            }
            AppLog.write("Tipo en la app: " + row.type);
            return label(row, id -> find(db, "id", id));
        } catch (SQLException error) {
            AppLog.write("Catalog error: " + error.getMessage());
            return null;
        }
    }

    static String label(Row row, Rows rows) throws SQLException {
        String special = special(row.type);
        if (special != null) {
            return special;
        }
        int seasons = 0;
        Set<Long> seen = new HashSet<>();
        Row current = row;
        while (current != null && seen.add(current.id) && seen.size() <= 15) {
            if (special(current.type) == null && !SECOND_PART.matcher(current.names).find()) {
                seasons++;
            }
            if (current.prequel == null || current.prequel <= 0) {
                break;
            }
            current = rows.byId(current.prequel);
            if (current == null) {
                return null;
            }
        }
        int named = 1;
        for (String name : row.names.split("[,\n]")) {
            named = Math.max(named, Metadata.season(name));
        }
        return "Temporada " + Math.max(Math.max(seasons, named), 1);
    }

    private static String special(String type) {
        String text = type.toLowerCase();
        if (text.contains("pel") || text.contains("movie")) {
            return "Pel\u00edcula";
        }
        if (text.contains("ova")) {
            return "OVA";
        }
        return text.contains("special") || text.contains("especial") ? "Especial" : null;
    }

    private static Row find(Connection db, String column, Object value) throws SQLException {
        String sql = "select id, name, name_alternative, type, prequel from AnimeEntity where " + column + " = ? limit 1";
        try (PreparedStatement ps = db.prepareStatement(sql)) {
            ps.setObject(1, value);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return null;
                }
                String other = rs.getString(3);
                long prequel = rs.getLong(5);
                return new Row(rs.getLong(1), rs.getString(2) + (other == null ? "" : "\n" + other),
                    rs.getString(4), rs.wasNull() ? null : prequel);
            }
        }
    }
}
