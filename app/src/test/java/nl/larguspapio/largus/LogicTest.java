package nl.larguspapio.largus;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.Test;

public class LogicTest {
    private static void is(Commands.Kind kind, String said) { assertEquals(said, kind, Commands.parse(said).kind); }

    @Test public void understandsOrders() {
        is(Commands.Kind.MAIL, "Largus, check my mail"); is(Commands.Kind.MAIL, "Controleer mijn mail"); is(Commands.Kind.MAIL, "Any new mail?".replace("Any new", "New"));
        is(Commands.Kind.DUTY_ON, "Hey Largus, start listening"); is(Commands.Kind.DUTY_OFF, "stop recording"); is(Commands.Kind.DUTY_OFF, "Stand down.");
        is(Commands.Kind.MISSED, "What did I miss?"); is(Commands.Kind.NEWS, "What's the news today?"); is(Commands.Kind.ORDER_LIST, "read my orders");
        assertEquals("Call the bank at ten", Commands.parse("Largus, remind me to Call the bank at ten").text);
        assertEquals(3, Commands.parse("Order 3 is done").number);
    }
    @Test public void leavesConversationAlone() {
        is(Commands.Kind.TALK, "What does China want in Africa?"); is(Commands.Kind.TALK, "Why did Russia check the mailing list of the UN?");
        is(Commands.Kind.TALK, "The news from Sweden is good, why is that?"); is(Commands.Kind.TALK, "Largus"); is(Commands.Kind.TALK, "");
        is(Commands.Kind.TALK, "Order in the world is changing?".replace("Order in", "Is the order in"));
    }
    @Test public void understandsTranslating() {
        is(Commands.Kind.LIVE_ON, "Largus, start translating"); is(Commands.Kind.LIVE_ON, "translate this call"); is(Commands.Kind.LIVE_ON, "Start met vertalen"); is(Commands.Kind.LIVE_OFF, "stop translating");
        is(Commands.Kind.TALK, "Translate good morning into Dutch"); is(Commands.Kind.TALK, "The interpreter was late");
    }
    @Test public void cutsSpeechAtSilence() {
        Utterance u = new Utterance(); java.util.Random r = new java.util.Random(1); int found = 0, frames = 0;
        for (int part = 0; part < 7; part++) for (int i = 0; i < (part % 2 == 0 ? 60 : 50); i++) {   // room noise, speech, noise, speech, noise, speech, noise
            short[] f = new short[Utterance.FRAME]; for (int k = 0; k < f.length; k++) f[k] = (short) (r.nextGaussian() * (part % 2 == 0 ? 60 : 3000));
            short[] s = u.add(f); if (s != null) { found++; frames = s.length / Utterance.FRAME; assertTrue("" + frames, frames >= 75 && frames <= 92); }
        }
        assertEquals(3, found);
        for (int i = 0; i < 100; i++) { short[] f = new short[Utterance.FRAME]; if (i < 5) java.util.Arrays.fill(f, (short) 9000); assertEquals(null, u.add(f)); }   // a knock is not speech
        byte[] w = Utterance.wav(new short[] {1, -2}); assertEquals(48, w.length); assertEquals(1, w[44]); assertEquals(-2, w[46]); assertEquals(-1, w[47]);
    }
    @Test public void readsTranslations() {
        Interpreter.Line l = Interpreter.read("nl\nWie is er verantwoordelijk?\nWho is responsible?", "en", "nl"); assertFalse(l.his); assertEquals("Who is responsible?", l.said); assertEquals("en", l.to);
        l = Interpreter.read("1. pap\n2. Bon dia\n\n3. Goedemorgen", "pap", "nl"); assertTrue(l.his); assertEquals("Goedemorgen", l.said); assertEquals("nl", l.to);
        assertEquals(null, Interpreter.read("none", "en", "nl")); assertEquals(null, Interpreter.read("de\na\nb", "en", "nl")); assertEquals(null, Interpreter.read(null, "en", "nl"));
        for (String c : Interpreter.CODES) assertTrue(Interpreter.opening(c).contains(c.equals("ar") ? "غوغل" : "Google"));
    }
    @Test public void findsFacts() {
        String r = Extract.report("We meet on Friday at 14:30. You must send the offer of €350 to info@example.com. Who pays the 10 percent? Call 06 12345678.");
        assertTrue(r, r.contains("To do:\n- You must send the offer")); assertTrue(r, r.contains("- Who pays the 10 percent?"));
        for (String s : new String[] {"Friday", "14:30", "€350", "10 percent", "info@example.com", "06 12345678"}) assertTrue(s + " in " + r, r.contains(s));
        assertEquals("", Extract.report("  ")); assertFalse(Extract.report("Nice weather.").contains(":"));
    }
    @Test public void readsMailHeaders() {
        assertEquals("Één café", Imap.decode("=?UTF-8?B?w4nDqW4=?= =?UTF-8?Q?_caf=C3=A9?="));
        assertEquals("plain", Imap.decode("plain")); assertEquals("Jan de Vries", Imap.sender("\"Jan de Vries\" <jan@example.com>")); assertEquals("a@b.nl", Imap.sender("<a@b.nl>"));
    }
    @Test public void readsUnreadMailAndChangesNothing() throws Exception {
        String h1 = "From: Ann <a@x.nl>\r\nSubject: First\r\n\r\n", h2 = "From: b@x.nl\r\nSubject: A long\r\n line\r\n\r\n";
        String server = "* OK hi\r\nA1 OK in\r\n* 2 EXISTS\r\nA2 OK [READ-ONLY]\r\n* SEARCH 7 12\r\nA3 OK\r\n* 1 FETCH (UID 7 BODY[HEADER.FIELDS (FROM SUBJECT)] {" + h1.length() + "}\r\n" + h1 + ")\r\n* 2 FETCH (UID 12 BODY[HEADER.FIELDS (FROM SUBJECT)] {" + h2.length() + "}\r\n" + h2 + ")\r\nA4 OK\r\n";
        ByteArrayOutputStream sent = new ByteArrayOutputStream();
        try (Imap box = new Imap(new ByteArrayInputStream(server.getBytes(StandardCharsets.UTF_8)), sent, () -> { })) {
            box.login("me", "pa\"ss");
            List<Imap.Mail> mails = box.unread(10);
            assertEquals(2, mails.size()); assertEquals("A long line", mails.get(0).subject); assertEquals("b@x.nl", mails.get(0).from); assertEquals("Ann", mails.get(1).from);
        }
        String out = sent.toString("UTF-8");
        assertTrue(out.contains("LOGIN \"me\" \"pa\\\"ss\"")); assertTrue(out.contains("EXAMINE INBOX")); assertFalse(out.matches("(?s).*(SELECT|STORE|COPY|MOVE|EXPUNGE|BODY\\[).*"));
    }
    @Test(expected = Imap.Refused.class) public void saysWhenTheSignInFails() throws Exception {
        new Imap(new ByteArrayInputStream("* OK hi\r\nA1 NO bad\r\n".getBytes(StandardCharsets.UTF_8)), new ByteArrayOutputStream(), () -> { }).login("a", "b");
    }
    @Test(expected = IOException.class) public void refusesLineBreaks() throws Exception { Imap.quote("a\r\nA9 DELETE INBOX"); }
}
