package smc.smedit.ui.display;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Edits the {@code <style>} tags in a display's text, the way the game's sign editor does
 * (SM: {@code DisplayStyleText}), so text written here reads the same in game.
 *
 * <p>Color and font carry on until the next tag that sets them, from right where the tag is.
 * Background, hologram, offset, rotation and background size belong to the whole sign; the last
 * tag wins.
 */
public final class DisplayStyleText {

    private static final Pattern TAG = Pattern.compile("<style>(.*?)</style>", Pattern.CASE_INSENSITIVE);

    /** The edited text, and the selection (or caret, when from == to) to leave the editor with. */
    public record Edit(String text, int from, int to) {
    }

    private DisplayStyleText() {
    }

    /** The short name for an attribute, which can also be spelled out. */
    static String key(String name) {
        return switch (name.trim().toLowerCase(Locale.ENGLISH)) {
            case "color" -> "c";
            case "font" -> "f";
            case "offset", "p", "pos", "position" -> "o";
            case "rot", "rotation" -> "r";
            case "holo", "holographic" -> "h";
            case "background" -> "bg";
            case "bs", "bgsize" -> "bgs";
            default -> name.trim().toLowerCase(Locale.ENGLISH);
        };
    }

    static String valueIn(String body, String key) {
        String value = null;
        for (String attribute : body.split(",")) {
            int eq = attribute.indexOf('=');
            if (eq > 0 && key(attribute.substring(0, eq)).equals(key)) {
                value = attribute.substring(eq + 1).trim();
            }
        }
        return value;
    }

    /** The body with key set to value, or without it if value is null. */
    private static String with(String body, String key, String value) {
        StringBuilder b = new StringBuilder();
        for (String attribute : body.split(",")) {
            int eq = attribute.indexOf('=');
            if (attribute.isBlank() || (eq > 0 && key(attribute.substring(0, eq)).equals(key))) {
                continue;
            }
            if (!b.isEmpty()) {
                b.append(',');
            }
            b.append(attribute);
        }
        if (value != null) {
            if (!b.isEmpty()) {
                b.append(',');
            }
            b.append(key).append('=').append(value);
        }
        return b.toString();
    }

    private static String tag(String body) {
        return "<style>" + body + "</style>";
    }

    /** The value of an attribute in effect at a position, or null if nothing before it sets one. */
    public static String valueAt(String text, String key, int position) {
        String value = null;
        Matcher m = TAG.matcher(text);
        while (m.find() && m.start() < position) {
            String v = valueIn(m.group(1), key);
            if (v != null) {
                value = v;
            }
        }
        return value;
    }

    /** The value of a whole-sign attribute (the last tag that sets it), or null. */
    public static String forSign(String text, String key) {
        return valueAt(text, key, text.length());
    }

    /** Sets an attribute that belongs to the whole sign. */
    public static String setForSign(String text, String key, String value) {
        Matcher m = TAG.matcher(text);
        int start = -1;
        int end = -1;
        String body = null;
        while (m.find()) {
            if (m.start() == 0 || valueIn(m.group(1), key) != null) {
                start = m.start();
                end = m.end();
                body = m.group(1);
            }
        }
        if (body == null) {
            return tag(key + "=" + value) + text;
        }
        return text.substring(0, start) + tag(with(body, key, value)) + text.substring(end);
    }

    /**
     * Sets an attribute for the selected text, or for everything after the caret if from == to. Puts
     * one tag before the selection and, if the text after it should look as it did, one after it
     * putting the old value back.
     *
     * @param unset what to go back to after the selection if nothing set the attribute before
     */
    public static Edit setForSelection(String text, int from, int to, String key, String value, String unset) {
        from = outsideTag(text, from, true);
        to = outsideTag(text, to, false);
        if (to < from) {
            to = from;
        }
        String head = text.substring(0, from);
        String mid = text.substring(from, to);
        String tail = text.substring(to);
        String after = valueAt(text, key, to);

        // line breaks at the ends only move the tags
        while (!mid.isEmpty() && mid.charAt(0) == '\n') {
            head += '\n';
            mid = mid.substring(1);
        }
        while (!mid.isEmpty() && mid.charAt(mid.length() - 1) == '\n') {
            tail = '\n' + tail;
            mid = mid.substring(0, mid.length() - 1);
        }

        // the value goes on a tag already right at the start, else a new one
        Matcher first = TAG.matcher(mid);
        int headTag = trailingTag(head);
        if (first.lookingAt()) {
            head += tag(with(first.group(1), key, value));
            mid = mid.substring(first.end());
        } else if (headTag >= 0) {
            head = head.substring(0, headTag)
                    + tag(with(head.substring(headTag + "<style>".length(), head.length() - "</style>".length()), key, value));
        } else {
            head += tag(key + "=" + value);
        }

        if (from == to) {
            return new Edit(head + mid + tail, head.length(), head.length());
        }

        // tags inside the selection no longer set it
        Matcher m = TAG.matcher(mid);
        StringBuilder stripped = new StringBuilder();
        while (m.find()) {
            String body = with(m.group(1), key, null);
            m.appendReplacement(stripped, Matcher.quoteReplacement(body.isEmpty() ? "" : tag(body)));
        }
        m.appendTail(stripped);
        mid = stripped.toString();

        String restore = "";
        String back = after == null ? unset : after;
        if (!tail.isBlank() && !back.equals(value)) {
            Matcher next = TAG.matcher(tail);
            int endTag = trailingTag(mid);
            if (next.lookingAt()) {
                if (valueIn(next.group(1), key) == null) {
                    tail = tag(with(next.group(1), key, back)) + tail.substring(next.end());
                }
            } else if (endTag >= 0) {
                restore = tag(with(mid.substring(endTag + "<style>".length(), mid.length() - "</style>".length()), key, back));
                mid = mid.substring(0, endTag);
            } else {
                restore = tag(key + "=" + back);
            }
        }
        return new Edit(head + mid + restore + tail, head.length(), head.length() + mid.length());
    }

    /** A position moved out of any tag it is inside, to the tag's start or end. */
    private static int outsideTag(String text, int position, boolean toStart) {
        Matcher m = TAG.matcher(text);
        while (m.find() && m.start() < position) {
            if (position < m.end()) {
                return toStart ? m.start() : m.end();
            }
        }
        return position;
    }

    /** Where the tag at the very end of some text starts, or -1. */
    private static int trailingTag(String s) {
        if (!s.toLowerCase(Locale.ENGLISH).endsWith("</style>")) {
            return -1;
        }
        int start = -1;
        Matcher m = TAG.matcher(s);
        while (m.find()) {
            if (m.end() == s.length()) {
                start = m.start();
            }
        }
        return start;
    }

    /** The {@code <style>} tag pattern, for the preview. */
    static Pattern tagPattern() {
        return TAG;
    }
}
