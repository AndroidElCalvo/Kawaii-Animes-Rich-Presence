import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Lector minimo de JSON: objetos a Map, listas a List, numeros a Long o Double. */
final class Json {
    private final String text;
    private int at;

    private Json(String text) {
        this.text = text;
    }

    static Object parse(String text) throws IOException {
        try {
            return new Json(text).value();
        } catch (RuntimeException error) {
            throw new IOException("JSON invalido", error);
        }
    }

    private Object value() {
        char c = next();
        if (c == '{') {
            Map<String, Object> map = new HashMap<>();
            while (next() != '}') {
                at--;
                if (next() != ',') {
                    at--;
                }
                String key = (String) value();
                expect(':');
                map.put(key, value());
            }
            return map;
        }
        if (c == '[') {
            List<Object> list = new ArrayList<>();
            while (next() != ']') {
                at--;
                if (next() != ',') {
                    at--;
                }
                list.add(value());
            }
            return list;
        }
        if (c == '"') {
            return string();
        }
        int start = at - 1;
        while (at < text.length() && ",]} \n\r\t".indexOf(text.charAt(at)) < 0) {
            at++;
        }
        String word = text.substring(start, at);
        switch (word) {
            case "null": return null;
            case "true": return true;
            case "false": return false;
            default:
                if (word.indexOf('.') >= 0 || word.indexOf('e') >= 0 || word.indexOf('E') >= 0) {
                    return Double.valueOf(word);
                }
                return Long.valueOf(word);
        }
    }

    private String string() {
        StringBuilder out = new StringBuilder();
        for (char c = text.charAt(at++); c != '"'; c = text.charAt(at++)) {
            if (c == '\\') {
                c = text.charAt(at++);
                switch (c) {
                    case 'n': c = '\n'; break;
                    case 't': c = '\t'; break;
                    case 'r': c = '\r'; break;
                    case 'b': c = '\b'; break;
                    case 'f': c = '\f'; break;
                    case 'u':
                        c = (char) Integer.parseInt(text.substring(at, at + 4), 16);
                        at += 4;
                        break;
                    default:
                }
            }
            out.append(c);
        }
        return out.toString();
    }

    private char next() {
        while (Character.isWhitespace(text.charAt(at))) {
            at++;
        }
        return text.charAt(at++);
    }

    private void expect(char wanted) {
        if (next() != wanted) {
            throw new IllegalStateException();
        }
    }
}
