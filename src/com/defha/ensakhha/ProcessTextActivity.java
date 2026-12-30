package com.defha.ensakhha;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.os.Bundle;
import android.widget.Toast;

/**
 * «انسخها» action in the system text-selection menu (PROCESS_TEXT):
 * translate, save to history, or copy the selected text.
 */
public class ProcessTextActivity extends Activity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        CharSequence cs = getIntent().getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT);
        String text = cs == null ? "" : cs.toString().trim();
        if (text.isEmpty()) {
            finish();
            return;
        }
        String[] options = {"ترجمة", "حفظ في السجل", "نسخ"};
        new AlertDialog.Builder(this)
                .setTitle("انسخها")
                .setItems(options, (d, which) -> {
                    if (which == 0) {
                        openTranslate(text);
                    } else if (which == 1) {
                        Store.Item item = new Store(this).add(text, Store.SRC_SHARED);
                        Toast.makeText(this,
                                item == null ? "النص محفوظ من قبل" : "حُفظ في انسخها",
                                Toast.LENGTH_SHORT).show();
                    } else {
                        ClipboardWatch.copyToClipboard(this, text);
                        // «نُسخ» card with a translate button, stays until
                        // the user closes it or taps translate.
                        new AlertDialog.Builder(this)
                                .setTitle("نُسخ النص")
                                .setPositiveButton("ترجمة", (d2, w2) -> {
                                    openTranslate(text);
                                    finish();
                                })
                                .setNegativeButton("إغلاق", (d2, w2) -> finish())
                                .setOnCancelListener(d2 -> finish())
                                .show();
                        return;
                    }
                    finish();
                })
                .setOnCancelListener(d -> finish())
                .show();
    }

    private void openTranslate(String text) {
        Intent i = new Intent(this, MainActivity.class)
                .putExtra("open_text", text)
                .putExtra("open_source", Store.SRC_SHARED)
                .putExtra("open_translate", true);
        startActivity(i);
    }
}
