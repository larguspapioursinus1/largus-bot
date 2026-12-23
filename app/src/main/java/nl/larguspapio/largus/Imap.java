package nl.larguspapio.largus;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

/** Reads sender and subject of unread mail over IMAP. EXAMINE opens the box read-only: nothing is marked, moved, sent or deleted. */
final class Imap implements Closeable {
    static final class Mail {
        final long uid; final String from, subject;
        Mail(long uid, String from, String subject) { this.uid = uid; this.from = from; this.subject = subject; }
    }
    static final class Refused extends IOException { Refused(String m) { super(m); } }

    private static final int MAX_LINE = 200_000, MAX_LITERAL = 500_000;
    private final InputStream in; private final OutputStream out; private final Closeable socket; private int tag;

    Imap(InputStream in, OutputStream out, Closeable socket) throws IOException {
        this.in = new BufferedInputStream(in); this.out = out; this.socket = socket;
        String hello = line();
        if (!hello.startsWith("* OK") && !hello.startsWith("* PREAUTH")) throw new IOException("The mail server did not greet us");
    }

    static Imap connect(String host) throws IOException {
        Socket plain = new Socket();
        try {
            plain.connect(new InetSocketAddress(host, 993), 15000);
            plain.setSoTimeout(20000);
            SSLSocket s = (SSLSocket) ((SSLSocketFactory) SSLSocketFactory.getDefault()).createSocket(plain, host, 993, true);
            s.startHandshake();
            if (!HttpsURLConnection.getDefaultHostnameVerifier().verify(host, s.getSession())) { s.close(); throw new IOException("The certificate is not for " + host); }
            return new Imap(s.getInputStream(), s.getOutputStream(), s);
        } catch (IOException e) { plain.close(); throw e; }
    }

    void login(String user, String password) throws IOException {
        try { command("LOGIN " + quote(user) + " " + quote(password)); }
        catch (Refused e) { throw new Refused("The mailbox refused the sign-in. Check the address and the app password."); }
    }

    /** The newest unread mails, newest first. */
    List<Mail> unread(int most) throws IOException {
        command("EXAMINE INBOX");
        List<String> ids = new ArrayList<>();
        for (String l : command("UID SEARCH UNSEEN")) if (l.startsWith("* SEARCH")) for (String id : l.substring(8).trim().split("\\s+")) if (id.matches("\\d+")) ids.add(id);
        List<Mail> mails = new ArrayList<>();
        if (ids.isEmpty()) return mails;
        ids.sort((a, b) -> Long.compare(Long.parseLong(a), Long.parseLong(b)));
        ids = ids.subList(Math.max(0, ids.size() - most), ids.size());
        Pattern uid = Pattern.compile("UID (\\d+)");
        for (String l : command("UID FETCH " + String.join(",", ids) + " (UID BODY.PEEK[HEADER.FIELDS (FROM SUBJECT)])")) {
            if (!l.contains(" FETCH ")) continue;
            Matcher m = uid.matcher(l);
            if (m.find()) mails.add(new Mail(Long.parseLong(m.group(1)), sender(header(l, "From")), header(l, "Subject")));
        }
        mails.sort((a, b) -> Long.compare(b.uid, a.uid));
        return mails;
    }

    @Override public void close() throws IOException { try { out.write("Z LOGOUT\r\n".getBytes(StandardCharsets.US_ASCII)); out.flush(); } catch (IOException ignored) { } socket.close(); }

    private List<String> command(String text) throws IOException {
        String t = "A" + (++tag);
        out.write((t + " " + text + "\r\n").getBytes(StandardCharsets.UTF_8)); out.flush();
        List<String> lines = new ArrayList<>();
        for (int n = 0; n < 5000; n++) {
            String l = response();
            if (l.startsWith(t + " ")) { if (l.startsWith(t + " OK")) return lines; throw new Refused("The mail server said no"); }
            lines.add(l);
        }
        throw new IOException("The mail server sent too much");
    }

    /** One response, with the literals {n} that belong to it read in. */
    private String response() throws IOException {
        StringBuilder all = new StringBuilder();
        while (true) {
            String l = line();
            all.append(l);
            Matcher m = Pattern.compile("\\{(\\d{1,9})\\}$").matcher(l);
            if (!m.find()) return all.toString();
            int size = Integer.parseInt(m.group(1));
            if (size > MAX_LITERAL) throw new IOException("A mail header is too large");
            byte[] b = new byte[size];
            for (int at = 0; at < size; ) { int n = in.read(b, at, size - at); if (n < 0) throw new IOException("The mail server hung up"); at += n; }
            all.append("\r\n").append(new String(b, StandardCharsets.UTF_8));
        }
    }

    private String line() throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        for (int c; (c = in.read()) != '\n'; ) {
            if (c < 0) throw new IOException("The mail server hung up");
            if (c != '\r') b.write(c);
            if (b.size() > MAX_LINE) throw new IOException("The mail server sent a line that is too long");
        }
        return new String(b.toByteArray(), StandardCharsets.UTF_8);
    }

    static String quote(String s) throws IOException {
        if (s.indexOf('\r') >= 0 || s.indexOf('\n') >= 0 || s.indexOf('\0') >= 0) throw new IOException("The address or password holds a line break");
        return '"' + s.replace("\\", "\\\\").replace("\"", "\\\"") + '"';
    }

    static String header(String all, String name) {
        Matcher m = Pattern.compile("(?im)^" + name + ":[ \\t]*(.*(?:\\r?\\n[ \\t]+.*)*)").matcher(all);
        return m.find() ? decode(m.group(1).replaceAll("\\r?\\n[ \\t]+", " ").trim()) : "";
    }

    static String sender(String from) {
        String name = from.replaceAll("\\s*<[^>]*>\\s*$", "").replaceAll("^\"|\"$", "").trim();
        return name.isEmpty() ? from.replaceAll("[<>]", "") : name;
    }

    /** RFC 2047: =?utf-8?B?...?= and =?utf-8?Q?...?= */
    static String decode(String s) {
        Matcher m = Pattern.compile("=\\?([^?*]+)(?:\\*[^?]*)?\\?([bBqQ])\\?([^?]*)\\?=").matcher(s.replaceAll("(\\?=)\\s+(=\\?)", "$1$2"));
        StringBuilder out = new StringBuilder();
        ByteArrayOutputStream held = new ByteArrayOutputStream(); String set = null; int end = 0;
        String src = s.replaceAll("(\\?=)\\s+(=\\?)", "$1$2");
        while (m.find()) {
            if (m.start() > end || (set != null && !set.equalsIgnoreCase(m.group(1)))) { flush(out, held, set); }
            out.append(src, end, m.start()); end = m.end(); set = m.group(1);
            try { held.write(m.group(2).equalsIgnoreCase("B") ? Base64.getMimeDecoder().decode(m.group(3)) : q(m.group(3))); } catch (IOException | IllegalArgumentException e) { flush(out, held, set); out.append(m.group()); }
        }
        flush(out, held, set);
        return out.append(src.substring(end)).toString();
    }

    private static void flush(StringBuilder out, ByteArrayOutputStream held, String set) {
        if (held.size() == 0) return;
        Charset c; try { c = Charset.forName(set); } catch (RuntimeException e) { c = StandardCharsets.UTF_8; }
        out.append(new String(held.toByteArray(), c)); held.reset();
    }

    private static byte[] q(String s) {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '_') b.write(' ');
            else if (c == '=' && i + 2 < s.length() && s.substring(i + 1, i + 3).matches("[0-9A-Fa-f]{2}")) { b.write(Integer.parseInt(s.substring(i + 1, i + 3), 16)); i += 2; }
            else b.write(c);
        }
        return b.toByteArray();
    }
}
