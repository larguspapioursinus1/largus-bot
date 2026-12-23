package nl.larguspapio.largus;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Finds the facts in a transcript, on the phone, with no AI: times, money, contacts, tasks and questions. */
final class Extract {
    private static final int F = Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE;
    private static final Pattern TIME = Pattern.compile("\\b(?:(?:[01]?\\d|2[0-3])[:.][0-5]\\d(?:\\s?(?:am|pm|uur))?|\\d{1,2}\\s?(?:am|pm|o'clock|uur)|(?:next |this |volgende |aanstaande )?(?:monday|tuesday|wednesday|thursday|friday|saturday|sunday|maandag|dinsdag|woensdag|donderdag|vrijdag|zaterdag|zondag)|tomorrow|tonight|morgen|vanavond|\\d{1,2} (?:january|february|march|april|may|june|july|august|september|october|november|december|januari|februari|maart|mei|juni|juli|augustus|oktober)(?: \\d{4})?|(?:january|february|march|april|may|june|july|august|september|october|november|december) \\d{1,2})\\b", F);
    private static final Pattern MONEY = Pattern.compile("[€$£]\\s?\\d[\\d.,]*(?:\\s?(?:k|million|billion|miljoen|miljard)\\b)?|\\b\\d[\\d.,]*\\s?(?:thousand |million |billion |duizend |miljoen |miljard )?(?:euros?|dollars?|pounds?|cents?|kronor|percent|procent)\\b|\\b\\d[\\d.,]*\\s?%", F);
    private static final Pattern CONTACT = Pattern.compile("[\\w.+-]+@[\\w-]+(?:\\.[\\w-]+)+|https?://\\S+|(?<![\\d.,])(?:\\+|0)\\d(?:[\\s-]?\\d){7,12}(?!\\d)", F);
    private static final Pattern TASK = Pattern.compile("\\b(?:need to|have to|has to|must|should|don't forget|do not forget|remember to|make sure|please|will send|will call|deadline|moet(?:en)?|vergeet niet|zorg dat|graag|afspraak|appointment)\\b", F);

    static List<String> all(Pattern p, String text, int most) {
        Set<String> found = new LinkedHashSet<>();
        Matcher m = p.matcher(text);
        while (m.find() && found.size() < most) found.add(m.group().trim().replaceAll("[.,]+$", ""));
        return new ArrayList<>(found);
    }

    static String report(String transcript) {
        String text = transcript == null ? "" : transcript.trim();
        if (text.isEmpty()) return "";
        List<String> tasks = new ArrayList<>(), questions = new ArrayList<>();
        for (String s : text.split("(?<=[.!?])\\s+|\\n+")) {
            s = s.trim();
            if (s.length() > 240) s = s.substring(0, 240) + "…";
            if (s.endsWith("?") && questions.size() < 8) questions.add(s);
            else if (TASK.matcher(s).find() && tasks.size() < 12) tasks.add(s);
        }
        StringBuilder out = new StringBuilder();
        add(out, "To do", tasks, "\n- ");
        add(out, "Questions", questions, "\n- ");
        add(out, "Times", all(TIME, text, 12), ", ");
        add(out, "Amounts", all(MONEY, text, 12), ", ");
        add(out, "Contacts", all(CONTACT, text, 12), ", ");
        return out.toString().trim();
    }

    private static void add(StringBuilder out, String head, List<String> found, String between) {
        if (found.isEmpty()) return;
        out.append(head).append(':').append(between.startsWith("\n") ? between : " ").append(String.join(between, found)).append('\n');
    }
    private Extract() {}
}
