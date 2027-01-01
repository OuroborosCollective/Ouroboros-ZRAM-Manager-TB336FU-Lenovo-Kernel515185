package org.ouroboroscollective.ozm;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Insets;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.View;
import android.view.WindowInsets;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.Spinner;
import android.widget.TextView;

import org.ouroboroscollective.ozm.core.MemoryFacts;
import org.ouroboroscollective.ozm.core.SampleStatus;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/** Read-only diagnostic UI. There is intentionally no swap activation control. */
public final class MainActivity extends Activity {
    private static final String STATE_SAMPLE = "sample";
    private static final String STATE_BASELINE = "baseline";
    private static final String STATE_BOOT = "boot";
    private static final String STATE_STORED_ID = "storedId";
    private static final long LOCAL_READ_TIMEOUT_MILLIS = 45_000;
    private static final long STORAGE_TIMEOUT_MILLIS = 10_000;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService measureExecutor = Executors.newSingleThreadExecutor();
    private final ExecutorService ioExecutor = Executors.newSingleThreadExecutor();

    private SamplingSession sampling;
    private ShizukuBridge bridge;
    private SessionStore store;
    private TextView deviceStatus;
    private TextView memoryStatus;
    private TextView swapStatus;
    private TextView sourceStatus;
    private TextView bridgeStatus;
    private TextView comparisonStatus;
    private TextView psiStatus;
    private TextView storageStatus;
    private TextView details;
    private Button measureButton;
    private Button startButton;
    private Button stopButton;
    private Button openStoredButton;
    private Spinner storedSpinner;
    private ArrayAdapter<String> storedAdapter;

    private volatile SampleCodec.Sample lastSample;
    private volatile SampleCodec.Sample baseline;
    private volatile BootBinding baselineBoot;
    private List<SessionStore.StoredSession> storedSessions = List.of();
    private List<SampleCodec.Sample> historicalSamples = List.of();
    private String selectedStoredId;
    private boolean started;
    private boolean destroyed;
    private boolean restored;
    private long liveWindowStartedNanos;
    private boolean liveWindowClosed = true;
    private boolean liveSourceShell;
    private int liveWindowGeneration;
    private boolean periodicActive;
    private boolean periodicShell;
    private int periodicGeneration;
    private boolean manualRunning;
    private boolean exportInFlight;
    private boolean exportPickerOpen;
    private byte[] pendingExportPayload;
    private SampleCodec.Sample pendingExportSample;
    private SampleCodec.Sample pendingExportBaseline;
    private BootBinding pendingExportBaselineBoot;
    private BootBinding pendingExportBinding;

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        deviceStatus = findViewById(R.id.device_status);
        memoryStatus = findViewById(R.id.memory_status);
        swapStatus = findViewById(R.id.swap_status);
        sourceStatus = findViewById(R.id.source_status);
        bridgeStatus = findViewById(R.id.bridge_status);
        comparisonStatus = findViewById(R.id.comparison_status);
        psiStatus = findViewById(R.id.psi_status);
        storageStatus = findViewById(R.id.storage_status);
        details = findViewById(R.id.details);
        measureButton = findViewById(R.id.measure_button);
        startButton = findViewById(R.id.start_periodic_button);
        stopButton = findViewById(R.id.stop_periodic_button);
        storedSpinner = findViewById(R.id.stored_spinner);
        openStoredButton = findViewById(R.id.open_stored_button);
        storedAdapter = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item);
        storedAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        storedSpinner.setAdapter(storedAdapter);

        store = new SessionStore(getApplicationContext());
        bridge = new ShizukuBridge(this, this::onBridgeState);
        sampling = new SamplingSession();
        restore(savedInstanceState);
        applyWindowInsets();

        measureButton.setOnClickListener(v -> manualMeasure());
        startButton.setOnClickListener(v -> startPeriodic(bridge.isConnected()));
        stopButton.setOnClickListener(v -> {
            invalidateExportSnapshot();
            stopPeriodic();
        });
        findViewById(R.id.connect_button).setOnClickListener(v -> bridge.connect());
        findViewById(R.id.disconnect_button).setOnClickListener(v -> bridge.disconnect());
        findViewById(R.id.baseline_button).setOnClickListener(v -> saveBaseline());
        findViewById(R.id.compare_button).setOnClickListener(v -> compare());
        findViewById(R.id.open_stored_button).setOnClickListener(v -> openStored());
        findViewById(R.id.export_button).setOnClickListener(v -> previewExport());
        findViewById(R.id.delete_button).setOnClickListener(v -> confirmDelete());
        refreshStored();
    }

    @Override protected void onStart() {
        super.onStart();
        started = true;
        if (sampling == null) sampling = new SamplingSession();
        if (exportPickerOpen) {
            // The result callback owns the transition back from SAF. Do not start a
            // new sampling window before that callback has validated the snapshot.
            stopButton.setEnabled(false);
            startButton.setEnabled(true);
            return;
        }
        try {
            bridge.start();
        } catch (RuntimeException e) {
            bridgeStatus.setText(getString(R.string.bridge_state,
                    ShizukuBridge.State.OFFLINE.name(), "SHIZUKU_LISTENER_FAILED"));
        }
        // A restored historical view stays intact until the user explicitly starts live sampling.
        if (!restored) startPeriodic(bridge.isConnected());
        else {
            stopButton.setEnabled(false);
            startButton.setEnabled(true);
        }
    }

    @Override protected void onStop() {
        // Only the SAF picker is allowed to pause a validated export snapshot. Any
        // other background transition invalidates it before the window is closed.
        if (!exportPickerOpen) invalidateExportSnapshot();
        started = false;
        stopPeriodic();
        try {
            bridge.stop();
        } catch (RuntimeException e) {
            // Local sampling has already stopped; no stale shell state is retained.
        }
        super.onStop();
    }

    @Override protected void onDestroy() {
        destroyed = true;
        clearExportSnapshot();
        periodicGeneration++;
        if (bridge != null) {
            try {
                bridge.close();
            } catch (RuntimeException e) {
                // Resources are released below; no result is reported as successful.
            }
        }
        if (sampling != null) {
            try {
                sampling.close();
            } catch (RuntimeException e) {
                // Continue releasing the remaining resources.
            }
        }
        if (store != null) {
            try {
                store.close();
            } catch (RuntimeException e) {
                // Continue releasing the remaining resources.
            }
        }
        measureExecutor.shutdownNow();
        ioExecutor.shutdownNow();
        main.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    @Override protected void onSaveInstanceState(Bundle outState) {
        SampleCodec.Sample sample = lastSample;
        if (sample != null) outState.putString(STATE_SAMPLE, sample.toJson());
        SampleCodec.Sample marked = baseline;
        if (marked != null) outState.putString(STATE_BASELINE, marked.toJson(false));
        BootBinding boot = baselineBoot;
        if (boot != null && boot.storageHash() != null)
            outState.putString(STATE_BOOT, boot.storageHash());
        if (restored && selectedStoredId != null) outState.putString(STATE_STORED_ID, selectedStoredId);
        super.onSaveInstanceState(outState);
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != ExportWriter.REQUEST_CREATE_DOCUMENT) return;
        try {
            if (destroyed) return;
            if (!exportPickerOpen) {
                // A source or lifecycle callback invalidated the preview while SAF was
                // open. Never fall back to a freshly encoded payload here.
                showStorageMessage(getString(R.string.export_source_changed));
                return;
            }
            if (resultCode != RESULT_OK || data == null || data.getData() == null) {
                showStorageMessage(getString(R.string.export_cancelled));
                return;
            }
            if (exportInFlight || destroyed) return;
            if (!exportSnapshotValid()) {
                showStorageMessage(getString(R.string.export_source_changed));
                return;
            }
            // The picker may have stopped this activity. Use only the payload that was
            // validated before SAF, and only while all source references are unchanged.
            final byte[] payload = pendingExportPayload.clone();
            exportInFlight = true;
            final Intent resultData = data;
            if (!executeIo(() -> {
                try {
                    ExportWriter.Result result = ExportWriter.write(
                            this, resultData.getData(), payload);
                    main.post(() -> {
                        exportInFlight = false;
                        if (!destroyed) showExportResult(result);
                    });
                } catch (Exception e) {
                    main.post(() -> {
                        exportInFlight = false;
                        if (!destroyed) showError(e);
                    });
                }
            })) {
                exportInFlight = false;
            }
            if (destroyed) exportInFlight = false;
        } finally {
            clearExportSnapshot();
            resumeAfterExportPicker();
        }
    }

    private void applyWindowInsets() {
        View root = findViewById(R.id.root);
        int left = root.getPaddingLeft();
        int top = root.getPaddingTop();
        int right = root.getPaddingRight();
        int bottom = root.getPaddingBottom();
        root.setOnApplyWindowInsetsListener((view, windowInsets) -> {
            Insets insets = windowInsets.getInsets(
                    WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            view.setPadding(left + insets.left, top + insets.top,
                    right + insets.right, bottom + insets.bottom);
            return windowInsets;
        });
        root.requestApplyInsets();
    }

    private void restore(Bundle state) {
        if (state == null) return;
        try {
            String sampleState = state.getString(STATE_SAMPLE);
            String markedState = state.getString(STATE_BASELINE);
            String bootState = state.getString(STATE_BOOT);
            SampleCodec.Sample restoredSample = sampleState == null ? null
                    : SampleCodec.Sample.fromJson(sampleState);
            SampleCodec.Sample restoredBaseline = markedState == null ? null
                    : SampleCodec.Sample.fromJson(markedState);
            BootBinding restoredBoot = bootState == null ? null
                    : BootBinding.fromStorageHash(bootState);
            if (restoredSample != null && restoredSample.session() <= 0)
                throw new IllegalArgumentException("UNBOUND_RESTORED_SAMPLE");
            if (restoredBaseline != null) {
                if (restoredBaseline.session() <= 0 || restoredBaseline.seq() <= 0)
                    throw new IllegalArgumentException("INVALID_RESTORED_BASELINE");
                if (restoredSample == null) {
                    SampleCodec.validateSeries(restoredBaseline, List.of(), restoredBoot);
                    restoredSample = restoredBaseline;
                } else if (restoredSample.seq() == restoredBaseline.seq()) {
                    // Saving a baseline does not duplicate it in the additional list. On
                    // rotation the same measurement can therefore occur in both state keys.
                    if (!sameSeriesForRestore(restoredBaseline, restoredSample, restoredBoot)
                            || !sameRedacted(restoredBaseline, restoredSample))
                        throw new IllegalArgumentException("MIXED_RESTORED_SERIES");
                    restoredSample = restoredBaseline;
                } else {
                    SampleCodec.validateSeries(restoredBaseline, List.of(restoredSample),
                            restoredBoot);
                }
            } else if (restoredSample != null) {
                SampleCodec.validateSeries(null, List.of(restoredSample), restoredBoot);
            }
            lastSample = restoredSample;
            baseline = restoredBaseline;
            baselineBoot = restoredBoot;
            historicalSamples = restoredSample == null ? List.of() : List.of(restoredSample);
            restored = restoredSample != null;
            selectedStoredId = restored ? state.getString(STATE_STORED_ID) : null;
            if (restored) render(lastSample);
        } catch (RuntimeException e) {
            lastSample = null;
            baseline = null;
            baselineBoot = null;
            historicalSamples = List.of();
            selectedStoredId = null;
            restored = false;
            showError(new IOException("INVALID_RESTORED_STATE"));
        }
    }

    private static boolean sameSeriesForRestore(SampleCodec.Sample first,
                                                 SampleCodec.Sample second,
                                                 BootBinding boot) {
        return boot == null ? SampleCodec.sameSeries(first, second)
                : SampleCodec.sameSeries(first, second, boot, boot);
    }

    private static boolean sameRedacted(SampleCodec.Sample first,
                                        SampleCodec.Sample second) {
        return SampleCodec.Sample.fromJson(first.toJson(false)).equals(
                SampleCodec.Sample.fromJson(second.toJson(false)));
    }

    private void beginLiveWindow(boolean shell) {
        liveWindowStartedNanos = SystemClock.elapsedRealtimeNanos();
        liveWindowClosed = false;
        liveSourceShell = shell;
        liveWindowGeneration++;
    }

    private void closeLiveWindow() {
        liveWindowClosed = true;
        liveSourceShell = false;
        liveWindowGeneration++;
    }

    private void startPeriodic(boolean shell) {
        if (!started || destroyed || sampling == null) return;
        invalidateExportSnapshot();
        stopPeriodic();
        // Every explicit periodic start begins a new continuous observation window.
        // Older samples remain historical and cannot be compared across this boundary.
        periodicShell = shell && bridge.isConnected();
        beginLiveWindow(periodicShell);
        final int generation = ++periodicGeneration;
        periodicActive = true;
        SamplingSession.Source source = periodicShell ? bridge::read : localSource();
        try {
            sampling.startPeriodic(source, new SamplingSession.Listener() {
                @Override public void onSample(SampleCodec.Sample sample) {
                    main.post(() -> {
                        if (destroyed || generation != periodicGeneration || !periodicActive) return;
                        restored = false;
                        historicalSamples = List.of();
                        render(sample);
                    });
                }

                @Override public void onError(Exception error) {
                    main.post(() -> {
                        if (!destroyed && generation == periodicGeneration && periodicActive)
                            showError(error);
                    });
                }
            });
        } catch (RuntimeException e) {
            periodicActive = false;
            closeLiveWindow();
            showError(e);
        }
        stopButton.setEnabled(periodicActive);
        startButton.setEnabled(!periodicActive);
    }

    private void stopPeriodic() {
        periodicActive = false;
        closeLiveWindow();
        periodicShell = false;
        periodicGeneration++;
        if (sampling != null) sampling.stopPeriodic();
        if (stopButton != null) stopButton.setEnabled(false);
        if (startButton != null) startButton.setEnabled(true);
        // The last values remain visible, but a stopped window is never presented as
        // current. This also covers the transition into the system document picker.
        if (lastSample != null && !destroyed && deviceStatus != null && details != null)
            render(lastSample);
    }

    private SamplingSession.Source localSource() {
        return new SamplingSession.Source() {
            @Override public SampleCodec.Sample read(long session, long seq) {
                return DeviceReader.capture(getApplicationContext(), session, seq);
            }

            @Override public long timeoutMillis() {
                return LOCAL_READ_TIMEOUT_MILLIS;
            }
        };
    }

    private void manualMeasure() {
        if (manualRunning || !started || destroyed) return;
        invalidateExportSnapshot();
        final boolean shell = bridge.isConnected();
        if (!periodicActive && !liveWindowClosed && liveSourceShell != shell)
            stopPeriodic();
        if (liveWindowClosed) {
            // A manual measurement after a stop also starts a new window. While it is
            // open, subsequent manual measurements remain in the same source series.
            beginLiveWindow(shell);
        }
        final int windowGeneration = liveWindowGeneration;
        final boolean useShell = periodicActive ? periodicShell : shell;
        manualRunning = true;
        measureButton.setEnabled(false);
        executeMeasure(() -> {
            SamplingSession.Source source = useShell ? bridge::read : localSource();
            SampleCodec.Sample sample = sampling.measure(source);
            main.post(() -> {
                if (destroyed || windowGeneration != liveWindowGeneration || liveWindowClosed)
                    return;
                restored = false;
                historicalSamples = List.of();
                render(sample);
            });
        }, windowGeneration);
    }

    private void executeMeasure(MeasurementTask task, int windowGeneration) {
        try {
            measureExecutor.execute(() -> {
                try {
                    task.run();
                } catch (Exception e) {
                    main.post(() -> {
                        if (!destroyed && windowGeneration == liveWindowGeneration
                                && !liveWindowClosed) showError(e);
                    });
                } finally {
                    main.post(() -> {
                        manualRunning = false;
                        if (!destroyed) measureButton.setEnabled(true);
                    });
                }
            });
        } catch (RuntimeException e) {
            manualRunning = false;
            measureButton.setEnabled(true);
            if (windowGeneration == liveWindowGeneration && !liveWindowClosed) showError(e);
        }
    }

    private interface MeasurementTask {
        void run() throws Exception;
    }

    private void onBridgeState(ShizukuBridge.State state, String detail) {
        main.post(() -> {
            if (destroyed) return;
            bridgeStatus.setText(getString(R.string.bridge_state, state.name(), detail));
            // stop() explicitly reports STOPPED while onStop is tearing down the old
            // generation. It must not invalidate a SAF snapshot or a newer window.
            if (state == ShizukuBridge.State.LOCAL && "STOPPED".equals(detail)) return;
            if (!started) return;
            // A real source transition invalidates the preview.
            invalidateExportSnapshot();
            if (state == ShizukuBridge.State.CONNECTED && periodicActive && !periodicShell)
                startPeriodic(true);
            else if (state != ShizukuBridge.State.CONNECTED && periodicActive && periodicShell)
                startPeriodic(false);
            else if (!periodicActive && !liveWindowClosed
                    && liveSourceShell != (state == ShizukuBridge.State.CONNECTED)) {
                // A manual-only window also ends when its source changes. The next
                // explicit measurement opens a fresh window with the new source.
                stopPeriodic();
            }
        });
    }

    private void render(SampleCodec.Sample sample) {
        render(sample, null);
    }

    private void render(SampleCodec.Sample sample, String error) {
        if (sample == null) return;
        // A source, session, build, or boot change must not silently delete a user-marked
        // baseline. Comparison and export perform their own binding checks and return
        // UNKNOWN instead of turning an incompatible historical value into a current one.
        if (lastSample != sample) invalidateExportSnapshot();
        lastSample = sample;
        String displayError = error == null ? null : errorLabel(error);
        deviceStatus.setText(getString(R.string.device_state,
                value(sample, "device_model"), value(sample, "device_sdk"),
                value(sample, "app_version"), sample.build()));
        sourceStatus.setText(getString(R.string.source_state, sample.source().name(),
                sample.session(), sample.seq()));
        try {
            MemoryFacts.Snapshot snapshot = MeasurementValues.snapshot(sample);
            memoryStatus.setText(error == null ? getString(R.string.memory_state,
                    bytes(snapshot.ramBytes()), bytes(snapshot.availableBytes()),
                    bytes(snapshot.swapBytes()), bytes(snapshot.usedSwapBytes()))
                    : getString(R.string.measurement_error, displayError));
            swapStatus.setText(getString(R.string.swap_state,
                    bytes(snapshot.swapBytes()), bytes(snapshot.usedSwapBytes()),
                    getString(snapshot.aboveFourGiB() ? R.string.yes : R.string.no)));
        } catch (IOException | RuntimeException e) {
            memoryStatus.setText(getString(R.string.measurement_error,
                    error == null ? "INVALID" : displayError));
            swapStatus.setText(getString(R.string.swap_unknown));
        }
        renderPsi(sample);
        StringBuilder text = new StringBuilder();
        if (restored) text.append(getString(R.string.historical_restored)).append('\n');
        else if (liveWindowClosed && error == null)
            text.append(getString(R.string.historical_not_current)).append('\n');
        if (error != null) text.append(getString(R.string.historical_not_current))
                .append('\n').append(getString(R.string.measurement_error, displayError)).append('\n');
        for (Map.Entry<String, SampleCodec.Field> entry
                : new TreeMap<>(sample.fields()).entrySet()) {
            // Boot identity is private binding evidence, not a user-facing measurement.
            if ("boot_hash".equals(entry.getKey())) continue;
            SampleCodec.Field field = entry.getValue();
            text.append(entry.getKey()).append('=').append(field.status().name());
            if (field.status() == SampleStatus.OK)
                text.append(' ').append(field.value());
            text.append(" [").append(field.unit()).append(',').append(field.scope()).append(']');
            if (field.capability() != MemoryFacts.Capability.UNKNOWN)
                text.append(" cap=").append(field.capability().name());
            text.append('\n');
        }
        details.setText(text.toString());
    }

    private void renderPsi(SampleCodec.Sample sample) {
        Long some = psiValue(sample, "psi_some_total");
        Long full = psiValue(sample, "psi_full_total");
        if (some == null || full == null) {
            psiStatus.setText(getString(R.string.psi_unknown));
            return;
        }
        String trend = getString(R.string.psi_no_trend);
        SampleCodec.Sample first = null;
        for (SampleCodec.Sample candidate : samplesFor(sample)) {
            if (sameSeriesForView(candidate, sample)
                    && candidate.timeNanos() < sample.timeNanos()
                    && psiValue(candidate, "psi_some_total") != null
                    && psiValue(candidate, "psi_full_total") != null) {
                first = candidate;
                break;
            }
        }
        if (first != null) {
            long firstSome = psiValue(first, "psi_some_total");
            long firstFull = psiValue(first, "psi_full_total");
            long elapsed = sample.timeNanos() - first.timeNanos();
            if (elapsed <= 0 || some < firstSome || full < firstFull) {
                trend = getString(R.string.psi_invalid);
            } else {
                double percent = (full - firstFull) * 100_000.0 / elapsed;
                trend = String.format(Locale.GERMANY, "%.3f %%", percent);
            }
        }
        // StringFormatMatches: psi_state erwartet %s; Long direkt zu uebergeben
        // ist zwar lauffaehig, aber lint-fehlerhaft. Zahlen locale-neutral wandeln.
        psiStatus.setText(getString(R.string.psi_state,
                Long.toString(some), Long.toString(full), trend));
    }

    private String errorLabel(String code) {
        if ("MEASUREMENT_GAP".equals(code)) return getString(R.string.measurement_gap);
        return code;
    }

    private void showError(Throwable error) {
        Throwable cause = unwrap(error);
        String code;
        if (cause instanceof TimeoutException) code = "TIMEOUT";
        else if (cause instanceof SecurityException) code = "DENIED";
        else if (cause instanceof IOException) {
            code = "MEASUREMENT_GAP".equals(cause.getMessage())
                    ? "MEASUREMENT_GAP" : "IO_ERROR";
        } else code = "INVALID";
        SampleCodec.Sample sample = lastSample;
        if (sample != null) render(sample, code);
        else {
            String label = errorLabel(code);
            memoryStatus.setText(getString(R.string.measurement_error, label));
            details.setText(getString(R.string.measurement_error, label));
        }
    }

    private static Throwable unwrap(Throwable error) {
        Throwable current = error;
        while (current instanceof ExecutionException && current.getCause() != null)
            current = current.getCause();
        return current;
    }

    private boolean outsideLiveWindow(SampleCodec.Sample sample) {
        return sample == null || liveWindowClosed
                || sample.timeNanos() < liveWindowStartedNanos;
    }

    private void saveBaseline() {
        SampleCodec.Sample current = lastSample;
        if (restored || current == null || current.session() <= 0 || current.seq() <= 0
                || outsideLiveWindow(current)) {
            showStorageMessage(getString(R.string.no_live_baseline));
            return;
        }
        invalidateExportSnapshot();
        final BootBinding boot = BootBinding.current();
        if (!hasIdentityBinding(current, boot)) {
            showStorageMessage(getString(R.string.baseline_identity_unknown));
            return;
        }
        final int windowGeneration = liveWindowGeneration;
        executeIo(() -> {
            try {
                // The baseline is the first element of a stored series. Additional samples
                // are supplied only when they are actually later measurements.
                SessionStore.StoredSession saved = await(store.save(current, List.of(), boot));
                main.post(() -> {
                    if (destroyed) return;
                    if (windowGeneration == liveWindowGeneration
                            && !restored && !liveWindowClosed) {
                        invalidateExportSnapshot();
                        baseline = saved.baseline();
                        baselineBoot = boot;
                        restored = false;
                        historicalSamples = List.of();
                        if (saved.status() == SampleStatus.OK)
                            showStorageMessage(getString(R.string.baseline_saved, saved.id()));
                        else
                            showStorageMessage(getString(R.string.baseline_incomplete, saved.id()));
                    }
                    refreshStored();
                });
            } catch (Exception e) {
                main.post(() -> {
                    if (!destroyed && windowGeneration == liveWindowGeneration) showError(e);
                });
            }
        });
    }

    private void compare() {
        SampleCodec.Sample current = lastSample;
        SampleCodec.Sample marked = baseline;
        if (current == null || marked == null) {
            showStorageMessage(getString(R.string.compare_missing));
            return;
        }
        if (restored) {
            showStorageMessage(getString(R.string.compare_historical));
            return;
        }
        if (outsideLiveWindow(current) || marked.timeNanos() < liveWindowStartedNanos) {
            comparisonStatus.setText(getString(R.string.comparison_unknown));
            return;
        }
        BootBinding currentBoot = BootBinding.current();
        if (!hasIdentityBinding(current, currentBoot)) {
            comparisonStatus.setText(getString(R.string.comparison_unknown));
            return;
        }
        MeasurementValues.Comparison result = MeasurementValues.compareDetailed(
                marked, current, baselineBoot, currentBoot);
        if (result.capacity() == MemoryFacts.Readback.UNKNOWN
                && result.usage() == MeasurementValues.UsageReadback.UNKNOWN) {
            comparisonStatus.setText(getString(R.string.comparison_unknown));
            return;
        }
        String delta = result.usageDeltaBytes() == null ? "unbekannt"
                : signedBytes(result.usageDeltaBytes());
        comparisonStatus.setText(getString(R.string.comparison_detailed,
                result.capacity().name(), result.usage().name(), delta));
    }

    private boolean sameSeriesForView(SampleCodec.Sample first,
                                      SampleCodec.Sample second) {
        return restored ? sameSeriesForRestore(first, second, baselineBoot)
                : SampleCodec.sameSeries(first, second);
    }

    private List<SampleCodec.Sample> samplesFor(SampleCodec.Sample current) {
        if (current == null) return List.of();
        if (restored) {
            if (!historicalSamples.isEmpty()) return historicalSamples;
            return baseline == null ? List.of(current) : List.of(baseline, current);
        }
        if (outsideLiveWindow(current)) return List.of(current);
        List<SampleCodec.Sample> result = new ArrayList<>();
        if (sampling != null) {
            for (SampleCodec.Sample sample : sampling.recent()) {
                if (sample.seq() < current.seq()
                        && sample.timeNanos() >= liveWindowStartedNanos
                        && SampleCodec.sameSeries(sample, current)) result.add(sample);
            }
        }
        while (result.size() >= SamplingSession.MAX_SAMPLES) result.remove(0);
        result.add(current);
        return List.copyOf(result);
    }

    /** Returns only samples following the separately stored baseline for export. */
    private List<SampleCodec.Sample> exportSamples(SampleCodec.Sample current) throws IOException {
        if (current == null) throw new IOException("NO_EXPORT_SAMPLE");
        List<SampleCodec.Sample> series = samplesFor(current);
        if (baseline == null) return series;
        if (!compatibleSeries(baseline, current) || baseline.seq() > current.seq())
            throw new IOException("MIXED_EXPORT_SERIES");
        List<SampleCodec.Sample> result = new ArrayList<>();
        for (SampleCodec.Sample sample : series) {
            if (sample.seq() > baseline.seq()) {
                if (!compatibleSeries(baseline, sample))
                    throw new IOException("MIXED_EXPORT_SERIES");
                result.add(sample);
            }
        }
        return List.copyOf(result);
    }

    private void previewExport() {
        if (exportInFlight || exportPickerOpen || manualRunning) {
            showStorageMessage(getString(R.string.export_in_progress));
            return;
        }
        final SampleCodec.Sample current = lastSample;
        final SampleCodec.Sample marked = baseline;
        final BootBinding boot = baselineBoot;
        try {
            // Capture one immutable preview snapshot. The result path never re-encodes
            // after SAF, because the picker can stop the activity and close the window.
            PreparedExport prepared = prepareExport();
            pendingExportPayload = prepared.payload();
            pendingExportSample = current;
            pendingExportBaseline = marked;
            pendingExportBaselineBoot = boot;
            pendingExportBinding = prepared.binding();
        } catch (IOException e) {
            clearExportSnapshot();
            showError(e);
            return;
        }
        int errors = 0;
        List<SampleCodec.Sample> previewSeries = new ArrayList<>();
        if (marked != null) previewSeries.add(marked);
        try {
            previewSeries.addAll(exportSamples(current));
        } catch (IOException e) {
            clearExportSnapshot();
            showError(e);
            return;
        }
        for (SampleCodec.Sample sample : previewSeries)
            for (SampleCodec.Field field : sample.fields().values())
                if (field.status() != SampleStatus.OK) errors++;
        String preview = getString(R.string.export_preview, BuildConfig.VERSION_NAME,
                current.build(), current.session(), current.seq(), errors);
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(R.string.export)
                .setMessage(preview)
                .setPositiveButton(R.string.export, (ignored, which) -> {
                    if (!exportSnapshotValid()) {
                        clearExportSnapshot();
                        showStorageMessage(getString(R.string.export_source_changed));
                        resumeAfterExportPicker();
                        return;
                    }
                    exportPickerOpen = true;
                    try {
                        startActivityForResult(ExportWriter.createDocumentIntent(),
                                ExportWriter.REQUEST_CREATE_DOCUMENT);
                    } catch (RuntimeException e) {
                        clearExportSnapshot();
                        resumeAfterExportPicker();
                        showError(e);
                    }
                })
                .setNegativeButton(android.R.string.cancel, (ignored, which) -> {
                    clearExportSnapshot();
                    resumeAfterExportPicker();
                })
                .setOnCancelListener(ignored -> {
                    clearExportSnapshot();
                    resumeAfterExportPicker();
                })
                .create();
        // Freeze only periodic callbacks. The continuous live window remains open so
        // the validated snapshot can survive the later SAF onStop transition.
        pausePeriodicForExport();
        try {
            dialog.show();
        } catch (RuntimeException e) {
            clearExportSnapshot();
            resumeAfterExportPicker();
            showError(e);
        }
    }

    private boolean exportSnapshotValid() {
        if (pendingExportPayload == null || pendingExportPayload.length == 0
                || pendingExportSample == null || pendingExportSample != lastSample
                || pendingExportBaseline != baseline
                || !sameBootBinding(pendingExportBaselineBoot, baselineBoot))
            return false;
        if (restored) return sameBootBinding(pendingExportBinding, baselineBoot);
        BootBinding currentBoot = BootBinding.current();
        return pendingExportBinding != null && pendingExportBinding.same(currentBoot)
                && hasIdentityBinding(lastSample, currentBoot)
                && (baseline == null || (baselineBoot != null && baselineBoot.same(currentBoot)));
    }

    private static boolean sameBootBinding(BootBinding first, BootBinding second) {
        if (first == second) return true;
        if (first == null || second == null) return false;
        String firstHash = first.storageHash();
        String secondHash = second.storageHash();
        return firstHash == null ? secondHash == null : firstHash.equals(secondHash);
    }

    /** Invalidates the preview without losing the SAF result transition state. */
    private void invalidateExportSnapshot() {
        pendingExportPayload = null;
        pendingExportSample = null;
        pendingExportBaseline = null;
        pendingExportBaselineBoot = null;
        pendingExportBinding = null;
    }

    private void clearExportSnapshot() {
        exportPickerOpen = false;
        invalidateExportSnapshot();
    }

    /** Stops new periodic callbacks without closing the current observation window. */
    private void pausePeriodicForExport() {
        if (!periodicActive) return;
        periodicActive = false;
        periodicGeneration++;
        if (sampling != null) sampling.stopPeriodic();
        stopButton.setEnabled(false);
        startButton.setEnabled(true);
    }

    /** Resumes the normal visible-window behavior after an SAF result, if needed. */
    private void resumeAfterExportPicker() {
        if (destroyed || !started || exportPickerOpen) return;
        try {
            bridge.start();
        } catch (RuntimeException e) {
            bridgeStatus.setText(getString(R.string.bridge_state,
                    ShizukuBridge.State.OFFLINE.name(), "SHIZUKU_LISTENER_FAILED"));
        }
        if (!restored) {
            if (!periodicActive) startPeriodic(bridge.isConnected());
        } else {
            stopButton.setEnabled(false);
            startButton.setEnabled(true);
        }
    }

    private record PreparedExport(byte[] payload, BootBinding binding) {}

    private PreparedExport prepareExport() throws IOException {
        SampleCodec.Sample current = lastSample;
        if (current == null) throw new IOException("NO_EXPORT_SAMPLE");
        if (!restored) {
            // A live export may only contain one continuous observation window. A stop,
            // restart, source change, or an older marked baseline must not be hidden by
            // an explicit export binding.
            if (outsideLiveWindow(current)
                    || (baseline != null && baseline.timeNanos() < liveWindowStartedNanos))
                throw new IOException("MEASUREMENT_GAP");
        }
        BootBinding binding = exportBinding(current);
        byte[] payload = ExportWriter.encode(BuildConfig.VERSION_NAME, baseline,
                exportSamples(current), binding);
        return new PreparedExport(payload, binding);
    }

    private BootBinding exportBinding(SampleCodec.Sample current) throws IOException {
        BootBinding currentBoot = BootBinding.current();
        if (restored) return baselineBoot;
        // A live sample must carry its own valid build and boot identity. An explicit
        // binding may supplement redacted historical storage, but must never make a
        // live sample with a missing boot hash exportable.
        if (!hasIdentityBinding(current, currentBoot))
            throw new IOException("LIVE_IDENTITY_UNKNOWN");
        if (baseline != null) {
            if (baselineBoot == null || !baselineBoot.same(currentBoot))
                throw new IOException("MIXED_EXPORT_SERIES");
        }
        return currentBoot;
    }

    private void showExportResult(ExportWriter.Result result) {
        if (result.readback())
            showStorageMessage(getString(R.string.export_verified,
                    result.bytes(), result.sha256()));
        else
            showStorageMessage(getString(R.string.export_not_verified,
                    result.status(), result.bytes()));
    }

    private void openStored() {
        int position = storedSpinner.getSelectedItemPosition();
        if (position < 0 || position >= storedSessions.size()) {
            showStorageMessage(getString(R.string.stored_invalid));
            return;
        }
        openStored(storedSessions.get(position));
    }

    private void openStored(SessionStore.StoredSession selected) {
        if (selected == null || selected.status() == SampleStatus.INVALID
                || selected.baseline() == null) {
            showStorageMessage(getString(R.string.stored_invalid));
            return;
        }
        invalidateExportSnapshot();
        stopPeriodic();
        List<SampleCodec.Sample> series = new ArrayList<>();
        series.add(selected.baseline());
        series.addAll(selected.samples());
        SampleCodec.Sample latest = series.get(series.size() - 1);
        baseline = selected.baseline();
        baselineBoot = BootBinding.fromStorageHash(selected.bootHash());
        historicalSamples = List.copyOf(series);
        selectedStoredId = selected.id();
        restored = true;
        render(latest);
        showStorageMessage(getString(R.string.stored_opened,
                selected.id(), selected.status().name()));
    }

    private void confirmDelete() {
        invalidateExportSnapshot();
        new AlertDialog.Builder(this)
                .setTitle(R.string.delete)
                .setMessage(R.string.delete_confirmation)
                .setPositiveButton(R.string.delete, (dialog, which) -> executeIo(() -> {
                    try {
                        int count = await(store.deleteAll());
                        main.post(() -> {
                            if (destroyed) return;
                            invalidateExportSnapshot();
                            baseline = null;
                            baselineBoot = null;
                            selectedStoredId = null;
                            showStorageMessage(getString(R.string.deleted_count, count));
                            refreshStored();
                        });
                    } catch (Exception e) {
                        main.post(() -> {
                            if (!destroyed) showError(e);
                        });
                    }
                }))
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void refreshStored() {
        executeIo(() -> {
            try {
                List<SessionStore.StoredSession> sessions = await(store.list());
                main.post(() -> {
                    if (destroyed) return;
                    String previous = currentStoredId();
                    storedSessions = sessions;
                    storedAdapter.clear();
                    if (sessions.isEmpty()) {
                        storedAdapter.add(getString(R.string.stored_none));
                        storedSpinner.setEnabled(false);
                        openStoredButton.setEnabled(false);
                    } else {
                        for (SessionStore.StoredSession session : sessions) {
                            String created = session.createdUtc() == null ? "UNKNOWN"
                                    : session.createdUtc();
                            storedAdapter.add(getString(R.string.stored_entry,
                                    session.id(), session.status().name(), created));
                        }
                        storedSpinner.setEnabled(true);
                        openStoredButton.setEnabled(true);
                        if (previous != null) {
                            for (int i = 0; i < sessions.size(); i++)
                                if (sessions.get(i).id().equals(previous)) {
                                    storedSpinner.setSelection(i);
                                    break;
                                }
                        }
                    }
                    int incomplete = 0;
                    for (SessionStore.StoredSession session : sessions)
                        if (session.status() != SampleStatus.OK) incomplete++;
                    storageStatus.setText(getString(R.string.storage_state,
                            sessions.size(), incomplete));
                    if (restored && selectedStoredId != null) {
                        for (SessionStore.StoredSession session : sessions)
                            if (session.id().equals(selectedStoredId)) {
                                openStored(session);
                                break;
                            }
                    }
                });
            } catch (Exception e) {
                main.post(() -> {
                    if (!destroyed) showError(e);
                });
            }
        });
    }

    private String currentStoredId() {
        int position = storedSpinner == null ? -1 : storedSpinner.getSelectedItemPosition();
        if (position >= 0 && position < storedSessions.size())
            return storedSessions.get(position).id();
        return selectedStoredId;
    }

    private void showStorageMessage(String message) {
        storageStatus.setText(getString(R.string.storage_message, message));
    }

    private boolean executeIo(Runnable task) {
        if (destroyed) return false;
        try {
            ioExecutor.execute(task);
            return true;
        } catch (RuntimeException e) {
            showError(e);
            return false;
        }
    }

    private static boolean hasIdentityBinding(SampleCodec.Sample sample, BootBinding boot) {
        return SampleCodec.hasLiveIdentity(sample, boot);
    }

    private boolean compatibleSeries(SampleCodec.Sample first,
                                     SampleCodec.Sample second) {
        if (restored) {
            return baselineBoot != null
                    ? SampleCodec.sameSeries(first, second, baselineBoot, baselineBoot)
                    : SampleCodec.sameSeries(first, second);
        }
        BootBinding currentBoot = BootBinding.current();
        if (baselineBoot == null || !baselineBoot.same(currentBoot)
                || !hasIdentityBinding(second, currentBoot))
            return false;
        return SampleCodec.sameSeries(first, second, baselineBoot, currentBoot);
    }

    private static <T> T await(Future<T> future) throws Exception {
        try {
            return future.get(STORAGE_TIMEOUT_MILLIS, TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            future.cancel(true);
            throw e;
        } catch (InterruptedException e) {
            future.cancel(true);
            Thread.currentThread().interrupt();
            throw e;
        }
    }

    private static String value(SampleCodec.Sample sample, String name) {
        SampleCodec.Field field = sample.fields().get(name);
        return field == null ? "UNKNOWN" : field.status() == SampleStatus.OK
                ? field.value() : field.status().name();
    }

    private static Long psiValue(SampleCodec.Sample sample, String name) {
        SampleCodec.Field field = sample.fields().get(name);
        if (field == null || field.status() != SampleStatus.OK || field.value() == null
                || !field.value().matches("[0-9]{1,19}")) return null;
        try {
            return Long.parseLong(field.value());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static String bytes(long value) {
        if (value == 0) return "0 B";
        return String.format(Locale.GERMANY, "%.2f GiB", value / (double) MemoryFacts.GIB);
    }

    private static String signedBytes(long value) {
        return value > 0 ? "+" + bytes(value) : bytes(value);
    }
}
