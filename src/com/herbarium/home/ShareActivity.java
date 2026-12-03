package com.herbarium.home;

import android.app.Activity;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/** "The computer" in the phone's share list: words go to the computer's clipboard, pictures and files to its Downloads. */
public class ShareActivity extends Activity {
    @SuppressWarnings("deprecation")
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        Theme t = Theme.get(this);
        LinearLayout col = Ui.column(this); col.setGravity(Gravity.CENTER);
        col.setPadding(t.dp(28), t.dp(28), t.dp(28), t.dp(28));
        col.setBackground(Paper.quick(t));
        TextView said = Ui.centered(Ui.text(this, t, Link.paired(this) ? "Sending to the computer…" : "This phone isn't paired with a computer yet.", 21, t.ink, Theme.regular));
        col.addView(said, Ui.wide());
        TextView ok = Ui.button(this, t, "Done", v -> finish());
        col.addView(ok, Ui.wide(t.sdp(18)));
        setContentView(col);
        if (!Link.paired(this)) return;

        Intent i = getIntent();
        List<Uri> files = new ArrayList<>();
        if (Intent.ACTION_SEND_MULTIPLE.equals(i.getAction())) { ArrayList<Uri> l = i.getParcelableArrayListExtra(Intent.EXTRA_STREAM); if (l != null) files.addAll(l); }
        else { Uri u = i.getParcelableExtra(Intent.EXTRA_STREAM); if (u != null) files.add(u); }
        String words = i.getStringExtra(Intent.EXTRA_TEXT);
        new Thread(() -> {
            int sent = 0;
            for (Uri u : files) {
                try (InputStream in = getContentResolver().openInputStream(u)) { if (in != null && Link.sendFile(this, name(u), in) != null) sent++; }
                catch (Exception x) { Problems.note("ShareActivity", x); }
            }
            boolean wordsSent = false;
            if (files.isEmpty() && words != null && !words.isEmpty()) {
                android.content.ClipboardManager cm = getSystemService(android.content.ClipboardManager.class);
                if (cm != null) cm.setPrimaryClip(android.content.ClipData.newPlainText("To the computer", words));
                java.util.concurrent.CountDownLatch done = new java.util.concurrent.CountDownLatch(1);
                runOnUiThread(() -> Link.sendClipboard(this, done::countDown));
                try { done.await(30, java.util.concurrent.TimeUnit.SECONDS); } catch (InterruptedException ignored) { /* the page closes anyway */ }
                wordsSent = Theme.prefs(this).getBoolean("linkLastOk", false);
            }
            int n = sent; boolean w = wordsSent;
            runOnUiThread(() -> said.setText(!files.isEmpty()
                    ? (n == files.size() ? (n == 1 ? "Sent. It's in Downloads, under From the phone." : "All " + n + " sent, to Downloads, under From the phone.")
                                         : "The computer couldn't be reached. Is it on, and on the same Wi-Fi?")
                    : w ? "Sent. The words are on the computer's clipboard." : "The computer couldn't be reached. Is it on, and on the same Wi-Fi?"));
        }).start();
    }

    private String name(Uri u) {
        try (Cursor c = getContentResolver().query(u, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst() && c.getString(0) != null) return c.getString(0);
        } catch (Exception x) { Problems.note("ShareActivity.name", x); }
        return "from-the-phone";
    }
}
