package nl.larguspapio.largus;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.StatusBarManager;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.Icon;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.text.InputType;
import android.util.Base64;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup.LayoutParams;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.io.IOException;
import java.util.ArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.json.JSONArray;
import org.json.JSONObject;

/** The conversation with Largus, by voice or by keys. */
public final class MainActivity extends Activity {
    private static final int FILE = 1, MIC_TALK = 2, MIC_DUTY = 3, NOTES = 4, MIC_LIVE = 5;
    private final ExecutorService work = Executors.newSingleThreadExecutor();
    private Store store; private Voice voice; private LinearLayout talk; private ScrollView scroll; private EditText input; private Button mic, duty; private SpeechRecognizer ear; private boolean speaking, closed;

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved); store = new Store(this); voice = new Voice(this); DutyService.channels(this);
        LinearLayout page = column(); page.setFitsSystemWindows(true); int p = dp(12); page.setPadding(p, p, p, p);
        TextView title = new TextView(this); title.setText("Largus"); title.setTextSize(30); title.setTextColor(Color.WHITE); title.setTypeface(Typeface.create("sans-serif-black", Typeface.NORMAL)); title.setAccessibilityHeading(true); title.setPadding(dp(6), 0, 0, dp(6)); page.addView(title);
        LinearLayout bar = new LinearLayout(this); duty = button("", v -> toggle()); bar.addView(duty); bar.addView(button("Translate", v -> live()));
        bar.addView(button("Mail", v -> hear("Check my mail"))); bar.addView(button("Report", v -> hear("What did I miss?"))); bar.addView(button("Open file", v -> pick())); bar.addView(button("Recordings", v -> records())); bar.addView(button("Field test", v -> test())); bar.addView(button("Settings", v -> settings()));
        HorizontalScrollView side = new HorizontalScrollView(this); side.setHorizontalScrollBarEnabled(false); side.addView(bar); page.addView(side);
        scroll = new ScrollView(this); talk = column(); scroll.addView(talk); page.addView(scroll, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1));
        LinearLayout foot = new LinearLayout(this); foot.setGravity(Gravity.CENTER_VERTICAL); input = new EditText(this); input.setHint("Speak your mind, sir"); input.setMaxLines(4); input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES); input.setImeOptions(EditorInfo.IME_ACTION_SEND);
        input.setOnEditorActionListener((v, a, e) -> { if (a == EditorInfo.IME_ACTION_SEND) { send(); return true; } return false; });
        foot.addView(input, new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1)); foot.addView(button("Send", v -> send())); mic = button("Talk", v -> { if (speaking) stopTalk(); else startTalk(); }); foot.addView(mic); page.addView(foot); for (int i = 0; i < bar.getChildCount(); i++) plate((Button) bar.getChildAt(i), false); for (int i = 1; i < foot.getChildCount(); i++) plate((Button) foot.getChildAt(i), foot.getChildAt(i) == mic); input.setTextColor(Color.WHITE); input.setHintTextColor(0xFFCFE3E4); setContentView(page);
        JSONArray old = store.list("talk"); for (int i = Math.max(0, old.length() - 20); i < old.length(); i++) { JSONObject o = old.optJSONObject(i); show("Largus".equals(o.optString("who")), o.optString("text")); }
        if (old.length() == 0) show(true, "At your service, sir. Tap Talk and speak, or type. Start with Settings for my mind and my voice, then tap Field test.");
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) requestPermissions(new String[] {Manifest.permission.POST_NOTIFICATIONS}, NOTES);
        if (saved == null) take(getIntent());
    }
    @Override protected void onNewIntent(Intent i) { super.onNewIntent(i); take(i); }
    @Override protected void onResume() { super.onResume(); state(); }
    @Override protected void onPause() { super.onPause(); stopTalk(); }
    @Override protected void onDestroy() { closed = true; if (ear != null) ear.destroy(); voice.close(); work.shutdown(); super.onDestroy(); }

    private void take(Intent i) {
        if (Intent.ACTION_SEND.equals(i.getAction())) { Uri u = i.getParcelableExtra(Intent.EXTRA_STREAM, Uri.class); if (u != null && "content".equals(u.getScheme())) open(u); }
        else if (i.getBooleanExtra("duty", false)) begin();
        else if (i.getBooleanExtra("live", false)) live();
    }

    // CONVERSATION
    private void send() { String t = input.getText().toString().trim(); if (t.isEmpty()) return; input.setText(""); hear(t); }

    private void hear(String said) {
        show(false, said); voice.quiet(); Commands.Command c = Commands.parse(said);
        if (c.kind == Commands.Kind.DUTY_ON) { boolean may = granted(); begin(); if (may) reply("On duty, sir. I am recording from now on."); return; }
        if (c.kind == Commands.Kind.DUTY_OFF) { DutyService.send(this, DutyService.STOP); reply("Standing down, sir."); duty.postDelayed(this::state, 400); return; }
        if (c.kind == Commands.Kind.LIVE_ON) { live(); return; }
        if (c.kind == Commands.Kind.LIVE_OFF) { LiveService.stop(this); reply("The translation has ended, sir. It is under Recordings."); return; }
        TextView wait = show(true, "…");
        work.execute(() -> { String a = new Brain(this).reply(c); runOnUiThread(() -> { if (closed) return; talk.removeView(wait); reply(a); }); });
    }
    private void reply(String text) { show(true, text); if (store.on("aloud", true)) voice.say(text, () -> { if (speaking) listen(); }); else if (speaking) listen(); }

    private TextView show(boolean his, String text) {
        TextView v = new TextView(this); v.setText(text); v.setTextSize(17); v.setTextIsSelectable(true); v.setPadding(dp(12), dp(10), dp(12), dp(10)); v.setBackground(round(his ? 0xFF063A41 : Color.WHITE)); v.setTextColor(his ? Color.WHITE : 0xFF0B4A52); v.setContentDescription((his ? "Largus: " : "You: ") + text);
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT); l.gravity = his ? Gravity.START : Gravity.END; l.setMargins(his ? 0 : dp(40), dp(4), his ? dp(40) : 0, dp(4)); talk.addView(v, l);
        scroll.post(() -> scroll.fullScroll(View.FOCUS_DOWN)); return v;
    }

    private void startTalk() {
        if (!granted()) { requestPermissions(new String[] {Manifest.permission.RECORD_AUDIO}, MIC_TALK); return; }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) { show(true, "This phone has no speech recognition, sir."); return; }
        speaking = true; mic.setText("Stop"); voice.quiet(); DutyService.send(this, DutyService.PAUSE); mic.postDelayed(this::listen, DutyService.running ? 400 : 0);
    }
    private void stopTalk() { if (!speaking) { return; } speaking = false; mic.setText("Talk"); if (ear != null) ear.cancel(); voice.quiet(); DutyService.send(this, DutyService.RESUME); }
    private void listen() {
        if (!speaking || closed) return;
        if (ear == null) {
            ear = SpeechRecognizer.isOnDeviceRecognitionAvailable(this) ? SpeechRecognizer.createOnDeviceSpeechRecognizer(this) : SpeechRecognizer.createSpeechRecognizer(this);
            ear.setRecognitionListener(new Transcriber.Listener() {
                @Override public void onReadyForSpeech(Bundle b) { input.setHint("Listening…"); }
                @Override public void onPartialResults(Bundle b) { String t = first(b); if (!t.isEmpty()) input.setHint(t); }
                @Override public void onResults(Bundle b) { input.setHint("Speak your mind, sir"); String t = first(b); if (t.isEmpty()) stopTalk(); else hear(t); }
                @Override public void onError(int e) { input.setHint("Speak your mind, sir"); boolean silent = e == SpeechRecognizer.ERROR_NO_MATCH || e == SpeechRecognizer.ERROR_SPEECH_TIMEOUT; if (!speaking) return; stopTalk(); if (e == SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE) ear.triggerModelDownload(ask()); if (!silent) show(true, Transcriber.why(e)); }
                private String first(Bundle b) { ArrayList<String> t = b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION); return t == null || t.isEmpty() ? "" : t.get(0).trim(); }
            });
        }
        ear.startListening(ask());
    }
    private Intent ask() { return new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM).putExtra(RecognizerIntent.EXTRA_LANGUAGE, store.get("language", "en-US")).putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true); }

    // DUTY
    private boolean granted() { return checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED; }
    private void toggle() { if (DutyService.running) DutyService.send(this, DutyService.STOP); else begin(); duty.postDelayed(this::state, 500); }
    private void begin() { if (granted()) { startForegroundService(new Intent(this, DutyService.class)); duty.postDelayed(this::state, 500); } else requestPermissions(new String[] {Manifest.permission.RECORD_AUDIO}, MIC_DUTY); }
    private void live() {
        if (LiveService.running) { LiveService.stop(this); show(true, "The translation has ended, sir. It is under Recordings."); return; }
        if (store.secret("gemini").isEmpty()) { show(true, "To translate I need a Gemini key, sir. Add it in Settings."); return; }
        if (!granted()) { requestPermissions(new String[] {Manifest.permission.RECORD_AUDIO}, MIC_LIVE); return; }
        stopTalk(); startForegroundService(new Intent(this, LiveService.class)); show(true, "I translate between " + Interpreter.name(store.get("mine", "en")) + " and " + Interpreter.name(store.get("theirs", "nl")) + " from now on, sir. You may leave this screen.");
    }
    private void state() { duty.setText(DutyService.running ? "Stop recording" : "Go on duty"); }
    @Override public void onRequestPermissionsResult(int code, String[] what, int[] how) {
        super.onRequestPermissionsResult(code, what, how); if (code == NOTES) return;
        if (how.length > 0 && how[0] == PackageManager.PERMISSION_GRANTED) { if (code == MIC_TALK) startTalk(); else if (code == MIC_LIVE) live(); else begin(); } else show(true, "Without the microphone I cannot listen, sir. You can allow it in the phone's settings for Largus.");
    }

    // FIELD TEST
    private void test() {
        stopTalk(); voice.quiet(); if (DutyService.running || LiveService.running) { show(true, "Stop recording and translating first, sir."); return; }
        TextView t = show(true, "The field test, sir.");
        work.execute(() -> { String r = new FieldTest(this, line -> runOnUiThread(() -> { if (!closed) { t.append("\n" + line); scroll.post(() -> scroll.fullScroll(View.FOCUS_DOWN)); } })).run(); runOnUiThread(() -> {
            if (closed) return; voice.say("The test is done, sir. If you hear me, my voice works.", null);
            Button b = plate(button("Share the report", v -> startActivity(Intent.createChooser(new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, r), "Share"))), true); talk.addView(b); scroll.post(() -> scroll.fullScroll(View.FOCUS_DOWN)); }); });
    }

    // RECORDINGS AND VIDEOS
    private void pick() { startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*").putExtra(Intent.EXTRA_MIME_TYPES, new String[] {"audio/*", "video/*"}), FILE); }
    @Override protected void onActivityResult(int code, int how, Intent data) { super.onActivityResult(code, how, data); if (code == FILE && how == RESULT_OK && data != null && data.getData() != null) open(data.getData()); }

    private void open(Uri u) {
        String type = getContentResolver().getType(u), name = name(u); TextView wait = show(true, "I am going through " + name + ", sir. A long one takes a while.");
        work.execute(() -> {
            String text = "", fault = null; try { text = Transcriber.text(this, u, store.get("language", "en-US")); } catch (IOException | SecurityException e) { fault = e.getMessage(); }
            String report = Extract.report(text), t = text, f = fault; if (!text.isEmpty()) store.add("records", Store.item("name", name, "text", text, "report", report));
            runOnUiThread(() -> {
                if (closed) return; talk.removeView(wait);
                show(true, f != null ? "I could not make out " + name + ", sir. " + f : t.isEmpty() ? "No words that I could make out in " + name + ", sir." : name + (report.isEmpty() ? "" : "\n\n" + report) + "\n\nWhat was said:\n" + Brain.cut(t, 3000));
                if (!t.isEmpty()) offer("Explain this (sends the text to Google)", () -> new Brain(this).explain(t));
                if (type != null && type.startsWith("video/")) offer("Look at the pictures too (sends the video to Google)", () -> look(u, type));
            });
        });
    }
    private String look(Uri u, String type) {
        String key = store.secret("gemini"); if (key.isEmpty()) return "That needs a Gemini key, sir. It is in Settings.";
        try { byte[] b = Gemini.read(getContentResolver().openInputStream(u), 14_000_000); return new Gemini(key).answer(Brain.CHARACTER + "\n\nThis is a video of his. Say what is seen and what is said, the text on screen, names, numbers and dates that appear, and what it means. Mark what is unclear.", "video", Base64.encodeToString(b, Base64.NO_WRAP), type); }
        catch (IOException | SecurityException e) { return "The file is too large".equals(e.getMessage()) ? "That video is over 14 MB, sir. Send me a shorter piece." : "I could not look at it, sir. " + e.getMessage(); }
    }
    private interface Job { String run(); }
    private void offer(String label, Job job) { Button b = plate(button(label, null), false); b.setOnClickListener(v -> { talk.removeView(b); TextView wait = show(true, "…"); work.execute(() -> { String a = job.run(); runOnUiThread(() -> { if (closed) return; talk.removeView(wait); reply(a); }); }); }); talk.addView(b); scroll.post(() -> scroll.fullScroll(View.FOCUS_DOWN)); }
    private String name(Uri u) { try (android.database.Cursor c = getContentResolver().query(u, new String[] {OpenableColumns.DISPLAY_NAME}, null, null, null)) { if (c != null && c.moveToFirst() && c.getString(0) != null) return c.getString(0); } catch (RuntimeException ignored) { } return "the file"; }

    private void records() {
        JSONArray all = store.list("records"); if (all.length() == 0) { show(true, "No recordings yet, sir."); return; }
        String[] names = new String[all.length()]; for (int i = 0; i < names.length; i++) { JSONObject o = all.optJSONObject(names.length - 1 - i); names[i] = Brain.time(o.optLong("at")) + "  " + Brain.cut(o.optString("text").replace('\n', ' '), 60); }
        new AlertDialog.Builder(this).setTitle("Recordings").setItems(names, (d, i) -> one(all, all.length() - 1 - i)).setNegativeButton("Delete all", (d, w) -> new AlertDialog.Builder(this).setMessage("Delete all " + all.length() + " recordings? This cannot be undone.").setPositiveButton("Delete", (x, y) -> store.clear("records")).setNegativeButton("Keep", null).show()).setPositiveButton("Close", null).show();
    }
    private void one(JSONArray all, int at) {
        JSONObject o = all.optJSONObject(at); String body = (o.optString("report") + "\n\n" + o.optString("text")).trim();
        new AlertDialog.Builder(this).setTitle(Brain.time(o.optLong("at"))).setMessage(body).setPositiveButton("Share as text", (d, w) -> startActivity(Intent.createChooser(new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, body), "Share"))).setNeutralButton("Explain", (d, w) -> offer("Explain it (sends the text to Google)", () -> new Brain(this).explain(o.optString("text"))))
            .setNegativeButton("Delete", (d, w) -> { JSONArray now = store.list("records"); for (int i = 0; i < now.length(); i++) if (now.optJSONObject(i).optLong("at") == o.optLong("at")) { now.remove(i); break; } store.save("records", now); }).show();
    }

    // SETTINGS
    private void settings() {
        LinearLayout f = column(); int p = dp(20); f.setPadding(p, p, p, p); boolean hasMail = !store.secret("mail").isEmpty(), hasKey = !store.secret("gemini").isEmpty();
        EditText user = field(f, "Mail address", store.get("mailUser", ""), false), host = field(f, "Mail server (IMAP)", store.get("mailHost", "imap.gmail.com"), false), pass = field(f, hasMail ? "App password (saved; leave empty to keep)" : "App password for the mailbox", "", true);
        CheckBox watch = check(f, "Look for new mail every 15 minutes", store.on("watch", true)); EditText key = field(f, hasKey ? "Gemini key (saved; leave empty to keep)" : "Gemini key, for conversation and voice", "", true), lang = field(f, "Language he hears: en-US, nl-NL", store.get("language", "en-US"), false);
        CheckBox aloud = check(f, "Speak aloud", store.on("aloud", true)), cloud = check(f, "His own voice, made by Google (else the phone's)", store.on("cloudVoice", true));
        android.widget.Spinner mine = choice(f, "When he translates, you speak", store.get("mine", "en")), theirs = choice(f, "And the other person speaks", store.get("theirs", "nl")); CheckBox tellMe = check(f, "Say their words aloud in my language", store.on("tellMe", true));
        TextView info = new TextView(this); info.setText("What you say to Largus, today's headlines and your open orders go to Google when he answers with the key. While he translates, the sound of everyone who speaks goes to Google too: tell them, and do not use it for secrets. With a free key Google may use it to improve its products. Background recordings stay on this phone unless you tap Explain."); info.setPadding(0, dp(12), 0, dp(12)); f.addView(info);
        f.addView(button("Add the tile to the pulled-down panel", v -> getSystemService(StatusBarManager.class).requestAddTileService(new ComponentName(this, DutyTile.class), "Largus", Icon.createWithResource(this, R.drawable.ic_bell), getMainExecutor(), r -> { })));
        f.addView(button("Add the translator tile", v -> getSystemService(StatusBarManager.class).requestAddTileService(new ComponentName(this, LiveTile.class), "Largus translator", Icon.createWithResource(this, R.drawable.ic_bell), getMainExecutor(), r -> { })));
        f.addView(button("Forget the mail password and the key", v -> { store.secret("mail", ""); store.secret("gemini", ""); store.set("voice", ""); MailJob.plan(this, false); Toast.makeText(this, "Forgotten", Toast.LENGTH_SHORT).show(); }));
        ScrollView s = new ScrollView(this); s.addView(f);
        new AlertDialog.Builder(this).setTitle("Settings").setView(s).setNegativeButton("Cancel", null).setPositiveButton("Save", (d, w) -> {
            String u = user.getText().toString().trim(), h = host.getText().toString().trim(); if (!u.equals(store.get("mailUser", "")) || !h.equals(store.get("mailHost", "imap.gmail.com"))) store.set("mailSeen", 0L);
            store.set("mailUser", u); store.set("mailHost", h); store.set("watch", watch.isChecked()); store.set("aloud", aloud.isChecked()); store.set("cloudVoice", cloud.isChecked()); String l = lang.getText().toString().trim(); store.set("language", l.isEmpty() ? "en-US" : l);
            String a = Interpreter.CODES[mine.getSelectedItemPosition()], b = Interpreter.CODES[theirs.getSelectedItemPosition()]; store.set("tellMe", tellMe.isChecked());
            if (a.equals(b)) show(true, "The two languages for translating are the same, sir, so I kept the old ones."); else { store.set("mine", a); store.set("theirs", b); }
            boolean ok = true; if (pass.length() > 0) ok = store.secret("mail", pass.getText().toString()); if (key.length() > 0) { ok &= store.secret("gemini", key.getText().toString().trim()); store.set("voice", ""); }
            MailJob.plan(this, watch.isChecked() && !u.isEmpty() && !store.secret("mail").isEmpty()); show(true, ok ? "Settings saved, sir." : "The phone would not lock the password away, so I did not keep it.");
        }).show();
    }

    private LinearLayout column() { LinearLayout l = new LinearLayout(this); l.setOrientation(LinearLayout.VERTICAL); return l; }
    private Button button(String text, View.OnClickListener tap) { Button b = new Button(this); b.setText(text); b.setAllCaps(false); b.setOnClickListener(tap); return b; }
    /** On the petrol page, not in a dialog. */
    private Button plate(Button b, boolean full) { b.setBackground(new RippleDrawable(ColorStateList.valueOf(0x44FFFFFF), round(full ? Color.WHITE : 0xFF13606A), null)); b.setTextColor(full ? 0xFF0B4A52 : Color.WHITE); b.setStateListAnimator(null); LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT); l.setMargins(dp(3), dp(3), dp(3), dp(3)); b.setLayoutParams(l); b.setMinHeight(dp(48)); return b; }
    private GradientDrawable round(int color) { GradientDrawable d = new GradientDrawable(); d.setColor(color); d.setCornerRadius(dp(10)); return d; }
    private android.widget.Spinner choice(LinearLayout f, String label, String code) {
        TextView t = new TextView(this); t.setText(label); f.addView(t); android.widget.Spinner s = new android.widget.Spinner(this); s.setId(View.generateViewId()); t.setLabelFor(s.getId()); s.setMinimumHeight(dp(48));
        s.setAdapter(new android.widget.ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, Interpreter.NAMES)); s.setSelection(Math.max(0, java.util.Arrays.asList(Interpreter.CODES).indexOf(code))); f.addView(s); return s;
    }
    private CheckBox check(LinearLayout f, String text, boolean on) { CheckBox c = new CheckBox(this); c.setText(text); c.setChecked(on); f.addView(c); return c; }
    private EditText field(LinearLayout f, String label, String value, boolean secret) {
        TextView t = new TextView(this); t.setText(label); f.addView(t); EditText e = new EditText(this); e.setId(View.generateViewId()); t.setLabelFor(e.getId()); e.setText(value); e.setSingleLine(true); e.setSaveEnabled(!secret);
        e.setInputType(secret ? InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD : InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS); f.addView(e); return e;
    }
    private int dp(int n) { return Math.round(n * getResources().getDisplayMetrics().density); }
}
