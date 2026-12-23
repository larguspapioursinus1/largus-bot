package nl.larguspapio.largus;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Turns what was said or typed into something Largus can do. English and Dutch. No Android here, so it can be tested. */
final class Commands {
    enum Kind { MAIL, DUTY_ON, DUTY_OFF, MISSED, NEWS, ORDER_ADD, ORDER_LIST, ORDER_DONE, LIVE_ON, LIVE_OFF, TALK }

    static final class Command {
        final Kind kind; final String text; final int number;
        Command(Kind kind, String text, int number) { this.kind = kind; this.text = text; this.number = number; }
    }

    private static final String NAME = "^\\s*(?:(?:hey|hi|hello|ok|okay|hé|hoi)\\s+)?(?:largus|largos|largest)?[\\s,.:!]*";
    private static final Pattern ADD = Pattern.compile("^(?:please\\s+)?(?:add(?: an?)? (?:order|task|note)|new order|order(?=\\s*:)|remember to|remind me to|onthoud|nieuwe opdracht|opdracht(?=\\s*:)|voeg toe)[\\s:,]+(.+)$", Pattern.DOTALL);
    private static final Pattern DONE = Pattern.compile("^(?:order|opdracht|task|number|nummer)\\s+(\\d+)\\s+(?:is\\s+)?(?:done|finished|klaar|gedaan)\\b.*$");
    private static final Pattern MAIL = Pattern.compile("^(?:please\\s+)?(?:(?:can|could) you\\s+)?(?:check|read|open|controleer|lees|bekijk)(?:\\s+\\w+){0,2}\\s+(?:e-?mails?|mail|inbox|post)\\b.*$|^(?:any|new) (?:e-?)?mails?\\b.*$|^(?:heb ik|is er) (?:nieuwe )?(?:e-?)?mail\\b.*$");
    private static final Pattern ON = Pattern.compile("^(?:start|begin)\\s+(?:listening|recording|duty|luisteren|opnemen|met luisteren|met opnemen)\\b.*$|^(?:go on duty|on duty|luister mee)\\b.*$");
    private static final Pattern OFF = Pattern.compile("^stop\\s+(?:listening|recording|duty|luisteren|opnemen|met luisteren|met opnemen)\\b.*$|^(?:go off duty|off duty|stand down)\\b.*$");
    private static final Pattern LIVE = Pattern.compile("^(?:(?:start|begin)\\s+)?(?:translat(?:e|ing|ion|or)|interpret(?:ing|er)?|vertalen|vertaal|met vertalen)(?:\\s+(?:this|the|dit|het)(?:\\s+(?:call|talk|conversation|gesprek))?)?\\s*[.!]*$");
    private static final Pattern LIVE_END = Pattern.compile("^stop\\s+(?:the\\s+)?(?:translating|translation|translator|interpreting|interpreter|vertalen|met vertalen)\\b.*$");
    private static final Pattern MISSED = Pattern.compile("^(?:what did (?:i miss|you hear)|what was said|report|brief me|wat heb (?:ik gemist|je gehoord)|rapport)\\b.*$");
    private static final Pattern NEWS = Pattern.compile("^(?:(?:what(?:'s| is) (?:in )?the |the |today's )?(?:news|headlines)|(?:wat is )?het nieuws|nieuws)\\s*(?:today|vandaag)?\\s*[?.!]*$");
    private static final Pattern LIST = Pattern.compile("^(?:(?:what are |read |show |list )?(?:me )?(?:my |the |open )*(?:orders|tasks)|(?:lees |toon )?(?:mijn |de )?opdrachten)\\s*[?.!]*$");

    static Command parse(String said) {
        String text = said == null ? "" : said.trim();
        String body = Pattern.compile(NAME, Pattern.CASE_INSENSITIVE).matcher(text).replaceFirst("");
        if (body.isEmpty()) return new Command(Kind.TALK, text, 0);
        String low = body.toLowerCase(Locale.ROOT).replace('\u2019', '\'');
        Matcher m = DONE.matcher(low);
        if (m.matches() && m.group(1).length() < 5) return new Command(Kind.ORDER_DONE, body, Integer.parseInt(m.group(1)));
        if (LIST.matcher(low).matches()) return new Command(Kind.ORDER_LIST, body, 0);
        m = ADD.matcher(low);
        if (m.matches() && low.length() == body.length()) return new Command(Kind.ORDER_ADD, body.substring(m.start(1)).trim(), 0);
        if (MAIL.matcher(low).matches()) return new Command(Kind.MAIL, body, 0);
        if (OFF.matcher(low).matches()) return new Command(Kind.DUTY_OFF, body, 0);
        if (ON.matcher(low).matches()) return new Command(Kind.DUTY_ON, body, 0);
        if (LIVE_END.matcher(low).matches()) return new Command(Kind.LIVE_OFF, body, 0);
        if (LIVE.matcher(low).matches()) return new Command(Kind.LIVE_ON, body, 0);
        if (MISSED.matcher(low).matches()) return new Command(Kind.MISSED, body, 0);
        if (NEWS.matcher(low).matches()) return new Command(Kind.NEWS, body, 0);
        return new Command(Kind.TALK, body, 0);
    }
    private Commands() {}
}
