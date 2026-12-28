package app.ringshift.ui;

import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.media.Ringtone;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.format.DateFormat;
import android.text.style.TextAppearanceSpan;
import android.view.View;
import android.widget.CheckBox;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.button.MaterialButtonToggleGroup;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.materialswitch.MaterialSwitch;

import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import app.ringshift.R;
import app.ringshift.core.AppState;
import app.ringshift.core.Mode;
import app.ringshift.core.OpResult;
import app.ringshift.core.RingShiftController;
import app.ringshift.core.Track;
import app.ringshift.system.AndroidRingtoneApplier;
import app.ringshift.system.Deps;
import app.ringshift.system.MediaImporter;
import app.ringshift.system.SimLines;

public final class MainActivity extends AppCompatActivity implements TrackAdapter.Listener {
    private static final String PREFS_UI = "ringshift_ui";
    private static final String KEY_PHONE_ASKED = "phone_perm_asked";

    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable refreshAfterPause = this::refresh;

    private RingShiftController controller;
    private MediaImporter importer;
    private TrackAdapter adapter;

    private MaterialSwitch switchEnabled;
    private TextView statusText, currentText, nextText, lastChangeText, warningText;
    private TextView errorText, permPhoneText, permWriteText, tracksTitle, emptyText, simStatusText;
    private View errorCard, permCard, progress, permIntro;
    private MaterialButton btnNext, btnPause, btnPermPhone, btnPermWrite, btnAdd;
    private MaterialButtonToggleGroup modeGroup;
    private CheckBox checkUnanswered, checkAllSims;

    /** Подавляет обработчики, пока интерфейс обновляется программно. */
    private boolean binding;
    private Ringtone preview;
    private String previewId;
    private View record;
    /** Мелодия, показанная при прошлой отрисовке: по её смене пластинка делает оборот. */
    private String shownCurrentId;

    private final ActivityResultLauncher<String[]> pickAudio =
            registerForActivityResult(new ActivityResultContracts.OpenMultipleDocuments(), this::onPicked);
    private final ActivityResultLauncher<String> requestPhone =
            registerForActivityResult(new ActivityResultContracts.RequestPermission(), granted -> {
                if (!granted) {
                    Toast.makeText(this, R.string.phone_denied_hint, Toast.LENGTH_LONG).show();
                }
                refresh();
            });

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        setContentView(R.layout.activity_main);
        View root = findViewById(R.id.root);
        ViewCompat.setOnApplyWindowInsetsListener(root, (view, insets) -> {
            Insets safe = insets.getInsets(WindowInsetsCompat.Type.systemBars()
                    | WindowInsetsCompat.Type.displayCutout());
            view.setPadding(safe.left, safe.top, safe.right, safe.bottom);
            return insets;
        });
        controller = Deps.controller(this);
        importer = new MediaImporter(this);

        switchEnabled = findViewById(R.id.switchEnabled);
        statusText = findViewById(R.id.statusText);
        currentText = findViewById(R.id.currentText);
        nextText = findViewById(R.id.nextText);
        lastChangeText = findViewById(R.id.lastChangeText);
        warningText = findViewById(R.id.warningText);
        errorText = findViewById(R.id.errorText);
        errorCard = findViewById(R.id.errorCard);
        permCard = findViewById(R.id.permCard);
        permIntro = findViewById(R.id.permIntro);
        permPhoneText = findViewById(R.id.permPhoneText);
        permWriteText = findViewById(R.id.permWriteText);
        tracksTitle = findViewById(R.id.tracksTitle);
        emptyText = findViewById(R.id.emptyText);
        progress = findViewById(R.id.progress);
        btnNext = findViewById(R.id.btnNext);
        btnPause = findViewById(R.id.btnPause);
        btnPermPhone = findViewById(R.id.btnPermPhone);
        btnPermWrite = findViewById(R.id.btnPermWrite);
        btnAdd = findViewById(R.id.btnAdd);
        modeGroup = findViewById(R.id.modeGroup);
        checkUnanswered = findViewById(R.id.checkUnanswered);
        checkAllSims = findViewById(R.id.checkAllSims);
        simStatusText = findViewById(R.id.simStatusText);

        record = findViewById(R.id.record);

        RecyclerView list = findViewById(R.id.trackList);
        list.setLayoutManager(new LinearLayoutManager(this));
        adapter = new TrackAdapter(this);
        list.setAdapter(adapter);

        switchEnabled.setOnCheckedChangeListener((b, checked) -> {
            if (!binding) {
                onToggleRotation(checked);
            }
        });
        btnNext.setOnClickListener(v -> runOp(controller::advance));
        btnPause.setOnClickListener(v -> runOp(controller::togglePause));
        btnAdd.setOnClickListener(v -> pickAudio.launch(new String[]{"audio/*", "application/ogg"}));
        btnPermPhone.setOnClickListener(v -> onPhonePermissionClick());
        btnPermWrite.setOnClickListener(v -> openWriteSettings());
        findViewById(R.id.btnDismissError).setOnClickListener(v -> {
            io.execute(controller::clearError);
            errorCard.setVisibility(View.GONE);
        });
        findViewById(R.id.btnInfo).setOnClickListener(v -> showInfo());

        modeGroup.addOnButtonCheckedListener((g, checkedId, isChecked) -> {
            if (!binding && isChecked) {
                Mode m = checkedId == R.id.btnModeRandom ? Mode.RANDOM : Mode.SEQUENTIAL;
                io.execute(() -> {
                    controller.setMode(m);
                    main.post(this::refresh);
                });
            }
        });
        checkUnanswered.setOnCheckedChangeListener((b, checked) -> {
            if (!binding) {
                io.execute(() -> controller.setRotateOnUnanswered(checked));
            }
        });
        checkAllSims.setOnCheckedChangeListener((b, checked) -> {
            if (!binding) {
                io.execute(() -> {
                    OpResult r = controller.setApplyAllSims(checked);
                    main.post(() -> {
                        if (!r.ok) {
                            showMessage(r.message);
                        }
                        refresh();
                    });
                });
            }
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        refresh();
        io.execute(() -> {
            controller.syncSecondSlotAfterUpgrade();
            main.post(this::refresh);
        });
    }

    @Override
    protected void onStop() {
        super.onStop();
        main.removeCallbacks(refreshAfterPause);
        stopPreview();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        main.removeCallbacks(refreshAfterPause);
        io.shutdown();
    }

    // ------------------------------------------------------------------ отрисовка

    private boolean hasPhonePermission() {
        return ContextCompat.checkSelfPermission(this, Manifest.permission.READ_PHONE_STATE)
                == PackageManager.PERMISSION_GRANTED;
    }

    private void refresh() {
        if (isDestroyed() || isFinishing()) {
            return;
        }
        AppState s = controller.snapshot();
        long pauseRemaining = s.pausedUntil - System.currentTimeMillis();
        boolean paused = s.enabled && pauseRemaining > 0;
        main.removeCallbacks(refreshAfterPause);
        if (paused) {
            main.postDelayed(refreshAfterPause, pauseRemaining);
        }
        boolean phone = hasPhonePermission();
        boolean write = Settings.System.canWrite(this);
        boolean supportsSecondSlot = AndroidRingtoneApplier.isSamsung();
        binding = true;
        try {
            switchEnabled.setChecked(s.enabled);
            modeGroup.check(s.mode == Mode.RANDOM ? R.id.btnModeRandom : R.id.btnModeSequential);
            checkUnanswered.setChecked(s.rotateOnUnanswered);
            checkAllSims.setChecked(supportsSecondSlot && s.applyAllSims);
            checkAllSims.setEnabled(supportsSecondSlot);
            if (!supportsSecondSlot) {
                simStatusText.setText(R.string.sim_system_default);
                simStatusText.setVisibility(View.VISIBLE);
            } else if (s.applyAllSims) {
                simStatusText.setText(phone ? simStatus(s, SimLines.active(this))
                        : getString(R.string.sim_needs_phone));
                simStatusText.setVisibility(View.VISIBLE);
            } else {
                simStatusText.setVisibility(View.GONE);
            }

            if (paused) {
                String until = DateFormat.getTimeFormat(this).format(new Date(s.pausedUntil));
                statusText.setText(getString(R.string.status_paused, until));
            } else if (s.enabled) {
                statusText.setText(getString(R.string.status_on, s.tracks.size(),
                        getString(s.mode == Mode.RANDOM ? R.string.mode_random_label : R.string.mode_sequential_label)));
            } else {
                statusText.setText(R.string.status_off);
            }
            Track cur = s.find(s.currentId);
            Track next = s.find(s.nextId);
            currentText.setText(emphasizeTitle(cur == null ? getString(R.string.current_none)
                    : getString(R.string.current_fmt, cur.title)));
            spinRecordOnChange(s.currentId);
            nextText.setText(next == null ? getString(R.string.next_none) : getString(R.string.next_fmt, next.title));
            if (s.lastChangeAt > 0) {
                String when = DateFormat.getMediumDateFormat(this).format(new Date(s.lastChangeAt)) + " "
                        + DateFormat.getTimeFormat(this).format(new Date(s.lastChangeAt));
                lastChangeText.setText(getString(R.string.last_change_fmt, when, s.rotations));
            } else {
                lastChangeText.setText(R.string.last_change_none);
            }
            btnNext.setEnabled(s.enabled);
            btnPause.setEnabled(s.enabled);
            btnPause.setVisibility(s.enabled ? View.VISIBLE : View.GONE);
            btnPause.setText(paused ? R.string.btn_resume : R.string.btn_pause);
            btnPause.setIconResource(paused ? R.drawable.ic_play : R.drawable.ic_pause);

            if (s.enabled && !phone) {
                warningText.setText(R.string.warn_no_phone);
                warningText.setVisibility(View.VISIBLE);
            } else if (s.enabled && !write) {
                warningText.setText(R.string.warn_no_write);
                warningText.setVisibility(View.VISIBLE);
            } else {
                warningText.setVisibility(View.GONE);
            }

            if (s.lastError != null && !s.lastError.isEmpty()) {
                errorText.setText(s.lastError);
                errorCard.setVisibility(View.VISIBLE);
            } else {
                errorCard.setVisibility(View.GONE);
            }

            // разрешения
            permCard.setVisibility(phone && write ? View.GONE : View.VISIBLE);
            permIntro.setVisibility(phone && write ? View.GONE : View.VISIBLE);
            if (phone) {
                permPhoneText.setText(R.string.perm_phone_ok);
                btnPermPhone.setVisibility(View.GONE);
            } else {
                permPhoneText.setText(R.string.perm_phone_need);
                btnPermPhone.setVisibility(View.VISIBLE);
                btnPermPhone.setText(isPhonePermanentlyDenied() ? R.string.perm_phone_btn_settings : R.string.perm_phone_btn);
            }
            if (write) {
                permWriteText.setText(R.string.perm_write_ok);
                btnPermWrite.setVisibility(View.GONE);
            } else {
                permWriteText.setText(R.string.perm_write_need);
                btnPermWrite.setVisibility(View.VISIBLE);
            }

            tracksTitle.setText(getString(R.string.tracks_title, s.tracks.size()));
            emptyText.setVisibility(s.tracks.isEmpty() ? View.VISIBLE : View.GONE);
            adapter.submit(s.tracks, s.currentId, s.nextId, s.enabled, previewId);
        } finally {
            binding = false;
        }
    }

    /** Первая строка — мелкая подпись, название мелодии под ней — крупно. */
    private CharSequence emphasizeTitle(String text) {
        SpannableString styled = new SpannableString(text);
        styled.setSpan(new TextAppearanceSpan(this, R.style.TextAppearance_RingShift_NowPlaying),
                text.indexOf('\n') + 1, text.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return styled;
    }

    private void spinRecordOnChange(String currentId) {
        if (shownCurrentId != null && currentId != null && !currentId.equals(shownCurrentId)) {
            record.animate().cancel();
            record.setRotation(0);
            record.animate().rotation(360).setDuration(900).start();
        }
        shownCurrentId = currentId;
    }

    /** Текст под опцией «все SIM»: какие линии активны и сменилась ли мелодия в слоте 2. */
    String simStatus(AppState s, List<SimLines.Line> lines) {
        StringBuilder b = new StringBuilder();
        boolean slot2Present = false;
        for (SimLines.Line l : lines) {
            String label = getString(R.string.sim_line_fmt,
                    getString(l.esim ? R.string.sim_kind_esim : R.string.sim_kind_sim),
                    l.name.isEmpty() ? "" : " «" + l.name + "»", l.slot + 1);
            String mark = null;
            if (l.slot >= 2) {
                mark = getString(R.string.sim_slot_unsupported);
            } else if (s.enabled && s.currentId != null) {
                if (l.slot == 0) {
                    mark = getString(R.string.sim_ok);
                } else if (s.sim2CheckedAt == 0) {
                    mark = getString(R.string.sim_pending);
                } else {
                    mark = getString(s.sim2Error == null ? R.string.sim_ok : R.string.sim_fail);
                }
            }
            if (l.slot == 1) {
                slot2Present = true;
            }
            if (b.length() > 0) {
                b.append('\n');
            }
            b.append(mark == null ? label : getString(R.string.sim_line_status_fmt, label, mark));
        }
        if (lines.isEmpty()) {
            b.append(getString(R.string.sim_lines_unknown));
        } else if (!slot2Present) {
            b.append('\n').append(getString(R.string.sim_slot2_empty));
        }
        if (s.enabled && s.sim2CheckedAt != 0 && s.sim2Error != null) {
            b.append('\n').append(getString(R.string.sim_slot2_error, s.sim2Error));
        }
        return b.toString();
    }

    private void setBusy(boolean busy) {
        progress.setVisibility(busy ? View.VISIBLE : View.GONE);
        btnAdd.setEnabled(!busy);
        btnNext.setEnabled(!busy && controller.snapshot().enabled);
        btnPause.setEnabled(!busy && controller.snapshot().enabled);
        switchEnabled.setEnabled(!busy);
    }

    private void showMessage(String message) {
        if (message == null || message.isEmpty() || isFinishing()) {
            return;
        }
        new MaterialAlertDialogBuilder(this).setMessage(message).setPositiveButton(R.string.ok, null).show();
    }

    // ------------------------------------------------------------------ действия

    private void onToggleRotation(boolean checked) {
        if (checked) {
            if (!hasPhonePermission()) {
                // Включить можно и без него, но предупредим заранее и сразу предложим выдать.
                Toast.makeText(this, R.string.warn_no_phone, Toast.LENGTH_LONG).show();
            }
            io.execute(() -> {
                OpResult r = controller.enable();
                main.post(() -> {
                    refresh();
                    if (!r.ok) {
                        if (r.needsWriteSettings) {
                            askForWriteSettings();
                        } else {
                            showMessage(r.message);
                        }
                    } else if (!hasPhonePermission()) {
                        onPhonePermissionClick();
                    }
                });
            });
        } else {
            io.execute(() -> {
                OpResult r = controller.disable();
                main.post(() -> {
                    refresh();
                    if (!r.ok) {
                        if (r.needsWriteSettings) {
                            askForWriteSettings();
                        } else {
                            showMessage(r.message);
                        }
                    } else {
                        Toast.makeText(this, r.message, Toast.LENGTH_SHORT).show();
                    }
                });
            });
        }
    }

    /** Выполняет операцию контроллера в фоне и показывает итог. */
    private void runOp(java.util.concurrent.Callable<OpResult> op) {
        io.execute(() -> {
            OpResult r;
            try {
                r = op.call();
            } catch (Exception e) {
                r = OpResult.fail(String.valueOf(e.getMessage()));
            }
            final OpResult result = r;
            main.post(() -> {
                refresh();
                if (!result.ok) {
                    if (result.needsWriteSettings) {
                        askForWriteSettings();
                    } else {
                        showMessage(result.message);
                    }
                } else if (result.message != null && !result.message.isEmpty()) {
                    Toast.makeText(this, result.message, Toast.LENGTH_SHORT).show();
                }
            });
        });
    }

    private void askForWriteSettings() {
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.need_write_title)
                .setMessage(R.string.need_write_message)
                .setPositiveButton(R.string.perm_write_btn, (d, w) -> openWriteSettings())
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private void openWriteSettings() {
        Intent i = new Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:" + getPackageName()));
        try {
            startActivity(i);
        } catch (RuntimeException e) {
            startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:" + getPackageName())));
        }
    }

    private boolean isPhonePermanentlyDenied() {
        boolean asked = getSharedPreferences(PREFS_UI, MODE_PRIVATE).getBoolean(KEY_PHONE_ASKED, false);
        return asked && !hasPhonePermission()
                && !shouldShowRequestPermissionRationale(Manifest.permission.READ_PHONE_STATE);
    }

    private void onPhonePermissionClick() {
        if (hasPhonePermission()) {
            return;
        }
        if (isPhonePermanentlyDenied()) {
            startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:" + getPackageName())));
            return;
        }
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.phone_rationale_title)
                .setMessage(R.string.phone_rationale_message)
                .setPositiveButton(R.string.perm_phone_btn, (d, w) -> {
                    getSharedPreferences(PREFS_UI, MODE_PRIVATE).edit().putBoolean(KEY_PHONE_ASKED, true).apply();
                    requestPhone.launch(Manifest.permission.READ_PHONE_STATE);
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private void showInfo() {
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.info_title)
                .setMessage(R.string.info_text)
                .setPositiveButton(R.string.ok, null)
                .setNeutralButton(R.string.info_battery, (d, w) -> {
                    try {
                        startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
                    } catch (RuntimeException e) {
                        startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                Uri.parse("package:" + getPackageName())));
                    }
                })
                .show();
    }

    // ------------------------------------------------------------------ импорт

    private void onPicked(List<Uri> uris) {
        if (uris == null || uris.isEmpty()) {
            return;
        }
        setBusy(true);
        Toast.makeText(this, R.string.import_progress, Toast.LENGTH_SHORT).show();
        io.execute(() -> {
            List<Track> imported = new ArrayList<>();
            List<String> errors = new ArrayList<>();
            AppState before = controller.snapshot();
            for (Uri uri : uris) {
                String label = uri.getLastPathSegment();
                try {
                    Track t = importer.importUri(uri);
                    label = t.displayName;
                    if (isDuplicate(before, imported, t)) {
                        importer.delete(t.uri);
                        errors.add(getString(R.string.import_error_line, t.displayName, getString(R.string.import_duplicate)));
                    } else {
                        imported.add(t);
                    }
                } catch (MediaImporter.ImportException e) {
                    errors.add(getString(R.string.import_error_line, label, e.getMessage()));
                } catch (RuntimeException e) {
                    errors.add(getString(R.string.import_error_line, label, String.valueOf(e.getMessage())));
                }
            }
            if (!imported.isEmpty()) {
                controller.addTracks(imported);
            }
            final int count = imported.size();
            main.post(() -> {
                setBusy(false);
                refresh();
                if (count > 0) {
                    Toast.makeText(this, getString(R.string.import_done, count), Toast.LENGTH_SHORT).show();
                }
                if (!errors.isEmpty() && !isFinishing()) {
                    new MaterialAlertDialogBuilder(this)
                            .setTitle(R.string.import_errors_title)
                            .setMessage(android.text.TextUtils.join("\n", errors))
                            .setPositiveButton(R.string.ok, null)
                            .show();
                }
            });
        });
    }

    /** Один и тот же файл (имя + размер) повторно не добавляем. */
    private static boolean isDuplicate(AppState state, List<Track> pending, Track t) {
        List<Track> all = new ArrayList<>(state.tracks);
        all.addAll(pending);
        for (Track e : all) {
            if (e.displayName.equals(t.displayName) && e.sizeBytes == t.sizeBytes) {
                return true;
            }
        }
        return false;
    }

    // ------------------------------------------------------------------ список

    @Override
    public void onPreview(Track t) {
        if (t.id.equals(previewId)) {
            stopPreview();
            refresh();
            return;
        }
        stopPreview();
        try {
            preview = RingtoneManager.getRingtone(this, Uri.parse(t.uri));
            if (preview == null) {
                throw new IllegalStateException();
            }
            preview.play();
            previewId = t.id;
        } catch (RuntimeException e) {
            preview = null;
            previewId = null;
            showMessage(getString(R.string.import_error_line, t.title, "не удалось воспроизвести"));
        }
        refresh();
    }

    private void stopPreview() {
        if (preview != null) {
            try {
                preview.stop();
            } catch (RuntimeException ignored) {
                // плеер уже остановлен системой
            }
        }
        preview = null;
        previewId = null;
    }

    @Override
    public void onSetNow(Track t) {
        runOp(() -> controller.setCurrent(t.id));
    }

    @Override
    public void onDelete(Track t) {
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.delete_title)
                .setMessage(getString(R.string.delete_message, t.title))
                .setPositiveButton(R.string.delete_confirm, (d, w) -> {
                    if (t.id.equals(previewId)) {
                        stopPreview();
                    }
                    io.execute(() -> {
                        List<Track> removed = new ArrayList<>();
                        OpResult r = controller.removeTrack(t.id, removed);
                        boolean fileGone = true;
                        for (Track rt : removed) {
                            fileGone = importer.delete(rt.uri);
                        }
                        final boolean gone = fileGone;
                        main.post(() -> {
                            refresh();
                            if (!r.ok) {
                                if (r.needsWriteSettings) {
                                    askForWriteSettings();
                                } else {
                                    showMessage(r.message);
                                }
                            } else if (!gone) {
                                showMessage(getString(R.string.file_left_behind));
                            } else if (r.message != null) {
                                Toast.makeText(this, r.message, Toast.LENGTH_SHORT).show();
                            }
                        });
                    });
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }
}
