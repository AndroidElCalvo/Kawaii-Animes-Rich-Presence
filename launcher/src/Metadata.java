import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Logo de la app y titulos en ingles via AniList, por HTTPS puro de Java. */
final class Metadata {
    private static final int TIMEOUT_MS = 5_000;
    private static final long RETRY_MS = 300_000;
    private static final Pattern ICON = Pattern.compile("\"icon\"\\s*:\\s*\"([^\"]*)\"");
    private static final Pattern SECOND_PART = Pattern.compile("(?i)\\b(part|cour) ([2-9]|II|III)\\b|\\b(2nd|3rd) (part|cour)\\b");
    private static final int MAX_CHAIN = 15;
    private static final String[] ROMAN = {"II", "III", "IV", "V", "VI", "VII", "VIII", "IX", "X"};
    private static final Pattern OVA_NAME = Pattern.compile("(?i)\\bovas?\\b");
    private static final Pattern MOVIE_NAME = Pattern.compile("(?i)\\b(movie|pel[i\u00ed]cula|gekijou?ban)\\b");
    private static final String FIELDS = "id format synonyms title { romaji english native } "
        + "relations { edges { relationType node { id type format } } }";

    interface Fetch {
        String send(String json) throws IOException;
    }

    Fetch fetch = json -> post("https://graphql.anilist.co/", json);
    private final Map<String, Info> infoCache = new HashMap<>();
    private final Map<String, Long> infoExpiry = new HashMap<>();

    static String appLogo() {
        try {
            String body = get("https://discord.com/api/v10/applications/" + Discord.CLIENT_ID + "/rpc");
            Matcher m = ICON.matcher(body);
            if (m.find()) {
                return "https://cdn.discordapp.com/app-icons/" + Discord.CLIENT_ID + "/" + m.group(1) + ".png?size=512";
            }
        } catch (Exception ignored) {
        }
        return "logo";
    }

    /** Titulo en ingles y "Temporada N", "Pelicula", "OVA" o "Especial", segun AniList. */
    static final class Info {
        final String title;
        final String label;

        Info(String title, String label) {
            this.title = title;
            this.label = label;
        }
    }

    Info info(String anime) {
        Long expires = infoExpiry.get(anime);
        Info cached = infoCache.get(anime);
        if (cached != null && (expires == null || System.currentTimeMillis() < expires)) {
            return cached;
        }
        String title = anime;
        String fromName = labelFromName(anime);
        String label = fromName != null ? fromName : "Temporada " + season(anime);
        Long nextExpiry = null;
        try {
            Map<?, ?> media = search(anime);
            Object english = map(media.get("title")).get("english");
            if (english != null) {
                title = (String) english;
            }
            String format = String.valueOf(media.get("format"));
            if (fromName != null) {
                label = fromName;
            } else if (format.equals("MOVIE")) {
                label = "Pel\u00edcula";
            } else if (format.equals("OVA")) {
                label = "OVA";
            } else if (format.equals("SPECIAL")) {
                label = "Especial";
            } else if (season(anime) == 1 && isRemake(media)) {
                label = "Temporada 1";
            } else {
                label = "Temporada " + countSeasons(media);
            }
        } catch (Exception error) {
            AppLog.write("AniList error: " + error);
            nextExpiry = System.currentTimeMillis() + RETRY_MS;
        }
        // Los datos de la app mandan sobre AniList; la correccion a mano, sobre todo
        String local = AppCatalog.label(anime);
        if (local != null) {
            label = local;
        }
        String forced = override(anime);
        if (forced != null) {
            label = forced;
        }
        Info info = new Info(cleanTitle(title, label), label);
        infoCache.put(anime, info);
        infoExpiry.put(anime, nextExpiry);
        return info;
    }

    /** Quita la temporada del final del titulo, porque ya sale en la linea de abajo. */
    static String cleanTitle(String title, String label) {
        if (!label.startsWith("Temporada ")) {
            return title;
        }
        Integer season = number(label.substring("Temporada ".length()));
        if (season == null) {
            return title;
        }
        String roman = season >= 2 && season <= 10 ? ROMAN[season - 2] : null;
        String n = String.valueOf(season);
        String ordinal = n + "(?:st|nd|rd|th|ra|da|ta|va|na|ma|a|\u00aa|\u00b0|\u00ba)?";
        String marker = "(?:season " + n + "|" + ordinal + " season|temporada " + n + "|" + ordinal + " temporada"
            + "|(?:segunda|tercera|cuarta|quinta|sexta) temporada|(?:second|third|fourth|fifth|sixth) season";
        if (season >= 2) {
            marker += "|" + n + "|\u222c" + (roman == null ? "" : "|" + roman);
        }
        marker += ")";
        String clean = title.replaceFirst("(?i)(?<!\\b(?:part|cour))(?:\\s*[:\\-\u2013(]\\s*|\\s+|(?=\u222c))" + marker + "\\)?\\s*$", "").trim();
        return clean.isEmpty() ? title : clean;
    }

    /** "OVA" o "Pelicula" cuando el propio nombre lo dice. */
    private static String labelFromName(String anime) {
        if (OVA_NAME.matcher(anime).find()) {
            return "OVA";
        }
        return MOVIE_NAME.matcher(anime).find() ? "Pel\u00edcula" : null;
    }

    /** Correcciones a mano en temporadas.txt, una por linea: Nombre del anime = Temporada 1 */
    private static String override(String anime) {
        try {
            for (String line : Files.readAllLines(AppLog.DATA_DIR.resolve("temporadas.txt"))) {
                int cut = line.lastIndexOf('=');
                if (cut > 0 && normalize(line.substring(0, cut)).equals(normalize(anime))) {
                    return line.substring(cut + 1).trim();
                }
            }
        } catch (IOException ignored) {
        }
        return null;
    }

    private static String normalize(String text) {
        return text.toLowerCase().replace("\u222c", "2").replaceAll("[^\\p{L}\\p{N}]", "");
    }

    /** Entre los resultados, el que se llama igual; si varios, la serie. */
    private Map<?, ?> search(String anime) throws IOException {
        String name = OVA_NAME.matcher(anime).replaceAll("").trim();
        String query = "{\"query\":\"query ($v: String) { Page(perPage: 15) { media(search: $v, type: ANIME) { "
            + FIELDS + " } } }\",\"variables\":{\"v\":\"" + escape(name) + "\"}}";
        Map<?, ?> page = map(map(map(Json.parse(fetch.send(query))).get("data")).get("Page"));
        Map<?, ?> best = null;
        int bestScore = -1;
        for (Object item : (List<?>) page.get("media")) {
            Map<?, ?> media = map(item);
            int score = score(media, normalize(name));
            if (score > bestScore) {
                best = media;
                bestScore = score;
            }
        }
        if (best == null) {
            throw new IOException("sin resultados para " + anime);
        }
        return best;
    }

    private static int score(Map<?, ?> media, String wanted) throws IOException {
        int score = 0;
        for (Object title : map(media.get("title")).values()) {
            if (title != null && normalize((String) title).equals(wanted)) {
                score = 4;
            }
        }
        if (score == 0 && media.get("synonyms") instanceof List) {
            for (Object other : (List<?>) media.get("synonyms")) {
                if (normalize(String.valueOf(other)).equals(wanted)) {
                    score = 2;
                }
            }
        }
        return isSeries(media.get("format")) ? score + 1 : score;
    }

    /** AniList marca los remakes como version alternativa de otra serie. */
    private static boolean isRemake(Map<?, ?> media) throws IOException {
        for (Object item : (List<?>) map(media.get("relations")).get("edges")) {
            Map<?, ?> edge = map(item);
            if ("ALTERNATIVE".equals(edge.get("relationType")) && isSeries(map(edge.get("node")).get("format"))) {
                return true;
            }
        }
        return false;
    }

    /** Recorre las precuelas: cuentan las series, no las peliculas, OVAs ni las "Part 2". */
    private int countSeasons(Map<?, ?> media) throws IOException {
        int seasons = 0;
        Set<Object> seen = new HashSet<>();
        while (media != null && seen.add(media.get("id"))) {
            if (isSeries(media.get("format")) && !isSecondPart(map(media.get("title")))) {
                seasons++;
            }
            Object previous = prequel(media);
            media = previous == null || seen.size() >= MAX_CHAIN ? null : media("id", "Int", String.valueOf(previous));
        }
        return Math.max(seasons, 1);
    }

    private static boolean isSeries(Object format) {
        return "TV".equals(format) || "TV_SHORT".equals(format) || "ONA".equals(format);
    }

    private static boolean isSecondPart(Map<?, ?> title) {
        return SECOND_PART.matcher(title.get("romaji") + " / " + title.get("english")).find();
    }

    private static Object prequel(Map<?, ?> media) throws IOException {
        Object found = null;
        for (Object item : (List<?>) map(media.get("relations")).get("edges")) {
            Map<?, ?> edge = map(item);
            Map<?, ?> node = map(edge.get("node"));
            if ("PREQUEL".equals(edge.get("relationType")) && "ANIME".equals(node.get("type"))) {
                if (found == null || isSeries(node.get("format"))) {
                    found = node.get("id");
                }
            }
        }
        return found;
    }

    private Map<?, ?> media(String argument, String type, String value) throws IOException {
        String query = "{\"query\":\"query ($v: " + type + ") { Media(" + argument + ": $v, type: ANIME) "
            + "{ " + FIELDS + " } }\","
            + "\"variables\":{\"v\":" + value + "}}";
        return map(map(map(Json.parse(fetch.send(query))).get("data")).get("Media"));
    }

    private static Map<?, ?> map(Object value) throws IOException {
        if (value instanceof Map) {
            return (Map<?, ?>) value;
        }
        throw new IOException("respuesta inesperada de AniList");
    }

    static String posterUrl(String poster) {
        String source = poster.startsWith("http") ? poster : "https://image.tmdb.org/t/p/w500" + poster;
        StringBuilder encoded = new StringBuilder();
        for (byte b : source.getBytes(StandardCharsets.UTF_8)) {
            char c = (char) (b & 0xFF);
            if ((c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9')
                || c == '-' || c == '_' || c == '.' || c == '~') {
                encoded.append(c);
            } else {
                encoded.append('%').append(String.format("%02X", b & 0xFF));
            }
        }
        return "https://wsrv.nl/?url=" + encoded + "&w=512&h=512&fit=contain&cbg=00000000&output=png";
    }

    static int season(String anime) {
        String[] words = anime.toLowerCase().trim().split("\\s+");
        for (int i = 0; i + 1 < words.length; i++) {
            if (words[i].endsWith("season")) {
                Integer n = number(words[i + 1]);
                if (n != null) {
                    return n;
                }
            }
            if (words[i + 1].startsWith("season") && endsOrdinal(words[i])) {
                Integer n = number(words[i]);
                if (n != null) {
                    return n;
                }
            }
        }
        return 1;
    }

    private static boolean endsOrdinal(String word) {
        return word.endsWith("st") || word.endsWith("nd") || word.endsWith("rd") || word.endsWith("th");
    }

    private static Integer number(String word) {
        String digits = word.replaceAll("^\\D+|\\D+$", "");
        try {
            return digits.isEmpty() ? null : Integer.parseInt(digits);
        } catch (NumberFormatException error) {
            return null;
        }
    }

    private static String escape(String text) {
        return text.replace("\\", "\\\\").replace("\"", "\\\"");
    }

    private static String get(String url) throws IOException {
        return read(open(url));
    }

    private static String post(String url, String json) throws IOException {
        HttpURLConnection connection = open(url);
        connection.setRequestMethod("POST");
        connection.setRequestProperty("Content-Type", "application/json");
        connection.setDoOutput(true);
        try (OutputStream out = connection.getOutputStream()) {
            out.write(json.getBytes(StandardCharsets.UTF_8));
        }
        return read(connection);
    }

    private static HttpURLConnection open(String url) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) URI.create(url).toURL().openConnection();
        connection.setConnectTimeout(TIMEOUT_MS);
        connection.setReadTimeout(TIMEOUT_MS);
        connection.setRequestProperty("User-Agent", "KawaiiPresence/1.0");
        return connection;
    }

    private static String read(HttpURLConnection connection) throws IOException {
        int status = connection.getResponseCode();
        if (status >= 400) {
            throw new IOException("HTTP " + status);
        }
        try (InputStream in = connection.getInputStream()) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
