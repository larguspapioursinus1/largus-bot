package nl.larguspapio.largus;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;
import java.io.IOException;
import java.util.List;

/** Looks for new mail about every 15 minutes, also when the app is closed and after a restart. */
public final class MailJob extends JobService {
    static void plan(Context c, boolean on) {
        JobScheduler s = c.getSystemService(JobScheduler.class); if (!on) { s.cancel(7); return; }
        if (s.getPendingJob(7) == null) s.schedule(new JobInfo.Builder(7, new ComponentName(c, MailJob.class)).setPeriodic(15 * 60000L).setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setPersisted(true).build());
    }
    @Override public boolean onStartJob(JobParameters p) {
        new Thread(() -> {
            boolean again = false;
            try {
                List<Imap.Mail> fresh = new Brain(this).fresh(); StringBuilder text = new StringBuilder();
                for (Imap.Mail m : fresh) text.append(m.from).append(": ").append(m.subject.isEmpty() ? "no subject" : m.subject).append('\n');
                if (!fresh.isEmpty()) DutyService.find(this, fresh.size() == 1 ? "New mail" : fresh.size() + " new mails", text.toString().trim());
            } catch (Imap.Refused e) { DutyService.find(this, "The mailbox refused me", e.getMessage()); plan(this, false); }   // no tries without end: that can lock an account
            catch (IOException e) { again = true; }
            jobFinished(p, again);
        }).start();
        return true;
    }
    @Override public boolean onStopJob(JobParameters p) { return true; }
}
