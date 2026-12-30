import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Logo de la app y titulos en ingles via AniList, por HTTPS puro de Java. */
final class Metadata {
    private static final int TIMEOUT_MS = 5_000;
    private static final long RETRY_MS = 300_000;
    private static final Pattern ICON = Pattern.compile("\"icon\"\\s*:\\s*\"([^\"]*)\"");
    private static final Pattern ENGLISH_TITLE = Pattern.compile("\"english\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"");

    private final Map<String, String> titleCache = new HashMap<>();
    private final Map<String, Long> titleExpiry = new HashMap<>();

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

    String english(String anime) {
        Long expires = titleExpiry.get(anime);
        if (titleCache.containsKey(anime) && (expires == null || System.currentTimeMillis() < expires)) {
            return titleCache.get(anime);
        }
        String title = anime;
        Long nextExpiry = System.currentTimeMillis() + RETRY_MS;
        try {
            String query = "{\"query\":\"query ($search: String) { Media(search: $search, type: ANIME) { title { english } } }\","
                + "\"variables\":{\"search\":\"" + escape(anime) + "\"}}";
            String body = post("https://graphql.anilist.co/", query);
            Matcher m = ENGLISH_TITLE.matcher(body);
            if (m.find()) {
                title = unescape(m.group(1));
                nextExpiry = null;
            } else if (body.contains("\"data\"")) {
                nextExpiry = null;
            }
        } catch (Exception ignored) {
        }
        titleCache.put(anime, title);
        titleExpiry.put(anime, nextExpiry);
        return title;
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

    private static String unescape(String text) {
        return text.replace("\\\"", "\"").replace("\\\\", "\\");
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
