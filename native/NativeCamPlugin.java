package com.geocam.app;

import android.Manifest;
import android.annotation.SuppressLint;
import android.content.ContentValues;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.PorterDuff;
import android.graphics.Rect;
import android.hardware.camera2.CaptureRequest;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.Environment;
import android.os.Handler;
import android.os.HandlerThread;
import android.provider.MediaStore;
import android.util.Base64;
import android.util.Range;
import android.util.Size;
import android.view.Surface;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import androidx.annotation.NonNull;
import androidx.camera.camera2.interop.Camera2CameraControl;
import androidx.camera.camera2.interop.CaptureRequestOptions;
import androidx.camera.core.Camera;
import androidx.camera.core.CameraEffect;
import androidx.camera.core.CameraSelector;
import androidx.camera.core.ExposureState;
import androidx.camera.core.FocusMeteringAction;
import androidx.camera.core.ImageCapture;
import androidx.camera.core.ImageCaptureException;
import androidx.camera.core.MeteringPoint;
import androidx.camera.core.Preview;
import androidx.camera.core.TorchState;
import androidx.camera.core.UseCaseGroup;
import androidx.camera.core.ZoomState;
import androidx.camera.core.resolutionselector.AspectRatioStrategy;
import androidx.camera.core.resolutionselector.ResolutionSelector;
import androidx.camera.core.resolutionselector.ResolutionStrategy;
import androidx.camera.effects.OverlayEffect;
import androidx.camera.lifecycle.ProcessCameraProvider;
import androidx.camera.video.FallbackStrategy;
import androidx.camera.video.MediaStoreOutputOptions;
import androidx.camera.video.PendingRecording;
import androidx.camera.video.Quality;
import androidx.camera.video.QualitySelector;
import androidx.camera.video.Recorder;
import androidx.camera.video.Recording;
import androidx.camera.video.VideoCapture;
import androidx.camera.video.VideoRecordEvent;
import androidx.camera.view.PreviewView;
import androidx.core.content.ContextCompat;
import androidx.lifecycle.LifecycleOwner;
import com.getcapacitor.JSObject;
import com.getcapacitor.PermissionState;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;
import com.getcapacitor.annotation.Permission;
import com.getcapacitor.annotation.PermissionCallback;
import com.google.common.util.concurrent.ListenableFuture;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.util.concurrent.TimeUnit;

@CapacitorPlugin(
    name = "NativeCam",
    permissions = {
        @Permission(strings = { Manifest.permission.CAMERA }, alias = "camera"),
        @Permission(strings = { Manifest.permission.RECORD_AUDIO }, alias = "audio")
    }
)
public class NativeCamPlugin extends Plugin {

    private PreviewView previewView;
    private ProcessCameraProvider provider;
    private ImageCapture imageCapture;
    private VideoCapture<Recorder> videoCapture;
    private OverlayEffect overlayEffect;
    private HandlerThread overlayThread;
    private Handler overlayHandler;
    private Recording activeRecording;
    private boolean recordingPaused = false;
    private boolean recordingAudioActual = false;
    private String recordingName = "";
    private final StampOverlayRenderer stampRenderer = new StampOverlayRenderer();
    private Camera camera;
    private boolean frontNow = false;
    private String modeNow = "photo";
    private String qualityNow = "standard";
    private boolean overlayActive = false;
    private long lastStatusEmitMs = 0L;

    private void ensureOverlayHandler() {
        if (overlayThread == null || !overlayThread.isAlive()) {
            overlayThread = new HandlerThread("GeoCamOverlay");
            overlayThread.start();
            overlayHandler = new Handler(overlayThread.getLooper());
        }
    }

    private void closeOverlay() {
        try {
            if (overlayEffect != null) {
                overlayEffect.clearOnDrawListener();
                overlayEffect.close();
            }
        } catch (Throwable ignored) {
        }
        overlayEffect = null;
        overlayActive = false;
    }

    private void shutdownOverlayThread() {
        closeOverlay();
        try {
            if (overlayThread != null) {
                overlayThread.quitSafely();
            }
        } catch (Throwable ignored) {
        }
        overlayThread = null;
        overlayHandler = null;
    }

    private void stopActiveRecordingQuietly() {
        try {
            if (activeRecording != null) {
                Recording r = activeRecording;
                activeRecording = null;
                recordingPaused = false;
                r.stop();
            }
        } catch (Throwable ignored) {
        }
    }

    private void removePreview() {
        closeOverlay();
        try {
            if (previewView != null && previewView.getParent() != null) {
                ((ViewGroup) previewView.getParent()).removeView(previewView);
            }
        } catch (Throwable ignored) {
        }
        previewView = null;
        imageCapture = null;
        videoCapture = null;
        camera = null;
    }

    private void resize(int w, int h) {
        ViewGroup.LayoutParams lp = previewView.getLayoutParams();
        if (lp == null) {
            lp = new ViewGroup.LayoutParams(w, h);
        }
        lp.width = w;
        lp.height = h;
        previewView.setLayoutParams(lp);
    }

    private int toSurfaceRotation(int rot) {
        return rot == 90 ? Surface.ROTATION_90
            : rot == 180 ? Surface.ROTATION_180
            : rot == 270 ? Surface.ROTATION_270
            : Surface.ROTATION_0;
    }

    private OverlayEffect buildOverlayEffect() {
        ensureOverlayHandler();
        OverlayEffect eff = new OverlayEffect(
            CameraEffect.VIDEO_CAPTURE,
            1,
            overlayHandler,
            err -> {
                JSObject o = new JSObject();
                o.put("message", "Video stamp overlay error: " + err);
                notifyListeners("camerr", o);
            }
        );
        eff.setOnDrawListener(frame -> {
            try {
                Canvas canvas = frame.getOverlayCanvas();
                canvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR);
                Rect crop = frame.getCropRect();
                int rot = frame.getRotationDegrees();
                boolean swap = (rot == 90 || rot == 270);
                float vw = swap ? crop.height() : crop.width();
                float vh = swap ? crop.width() : crop.height();
                if (vw > 0 && vh > 0) {
                    canvas.save();
                    canvas.translate(crop.exactCenterX(), crop.exactCenterY());
                    canvas.rotate(-rot);
                    if (frame.isMirroring()) {
                        canvas.scale(-1f, 1f);
                    }
                    canvas.translate(-vw / 2f, -vh / 2f);
                    stampRenderer.draw(canvas, vw, vh);
                    canvas.restore();
                }
            } catch (Throwable ignored) {
            }
            return true;
        });
        return eff;
    }

    private QualitySelector buildQualitySelector(String q) {
        Quality preferred = "high".equals(q) ? Quality.FHD : Quality.HD;
        return QualitySelector.from(preferred, FallbackStrategy.lowerQualityOrHigherThan(Quality.SD));
    }

    private void bindCamera(final PluginCall call, final boolean front, final String mode, final String quality) {
        frontNow = front;
        modeNow = "video".equals(mode) ? "video" : "photo";
        qualityNow = "high".equals(quality) ? "high" : "standard";

        try {
            stopActiveRecordingQuietly();
            closeOverlay();
            provider.unbindAll();
            imageCapture = null;
            videoCapture = null;

            Preview preview = new Preview.Builder().build();
            preview.setSurfaceProvider(previewView.getSurfaceProvider());
            CameraSelector selector = front ? CameraSelector.DEFAULT_FRONT_CAMERA : CameraSelector.DEFAULT_BACK_CAMERA;

            if ("video".equals(modeNow)) {
                Recorder recorder = new Recorder.Builder()
                    .setQualitySelector(buildQualitySelector(qualityNow))
                    .build();
                videoCapture = VideoCapture.withOutput(recorder);
                try {
                    overlayEffect = buildOverlayEffect();
                    UseCaseGroup group = new UseCaseGroup.Builder()
                        .addUseCase(preview)
                        .addUseCase(videoCapture)
                        .addEffect(overlayEffect)
                        .build();
                    camera = provider.bindToLifecycle((LifecycleOwner) getActivity(), selector, group);
                    overlayActive = true;
                } catch (Throwable ovErr) {
                    closeOverlay();
                    provider.unbindAll();
                    preview = new Preview.Builder().build();
                    preview.setSurfaceProvider(previewView.getSurfaceProvider());
                    Recorder recFallback = new Recorder.Builder()
                        .setQualitySelector(buildQualitySelector(qualityNow))
                        .build();
                    videoCapture = VideoCapture.withOutput(recFallback);
                    camera = provider.bindToLifecycle((LifecycleOwner) getActivity(), selector, preview, videoCapture);
                    JSObject warn = new JSObject();
                    warn.put("message", "Live video stamp unavailable on this device (" + ovErr.getMessage() + "). Recording without stamp.");
                    notifyListeners("camerr", warn);
                }
            } else {
                ResolutionSelector sel = new ResolutionSelector.Builder()
                    .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
                    .setResolutionStrategy(new ResolutionStrategy(new Size(4000, 3000), ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER))
                    .build();
                imageCapture = new ImageCapture.Builder()
                    .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
                    .setResolutionSelector(sel)
                    .build();

                try {
                    camera = provider.bindToLifecycle((LifecycleOwner) getActivity(), selector, preview, imageCapture);
                } catch (Throwable first) {
                    provider.unbindAll();
                    preview = new Preview.Builder().build();
                    preview.setSurfaceProvider(previewView.getSurfaceProvider());
                    imageCapture = new ImageCapture.Builder().build();
                    camera = provider.bindToLifecycle((LifecycleOwner) getActivity(), selector, preview, imageCapture);
                }
            }

            ZoomState zs = camera.getCameraInfo().getZoomState().getValue();
            JSObject ret = new JSObject();
            ret.put("min", zs != null ? zs.getMinZoomRatio() : 1.0);
            ret.put("max", zs != null ? zs.getMaxZoomRatio() : 1.0);
            ret.put("zoom", zs != null ? zs.getZoomRatio() : 1.0);
            ret.put("hasFlash", camera.getCameraInfo().hasFlashUnit());
            ret.put("mode", modeNow);
            ret.put("videoOverlay", overlayActive);
            ret.put("hasAudioPermission", getPermissionState("audio") == PermissionState.GRANTED);
            ExposureState es = camera.getCameraInfo().getExposureState();
            Range<Integer> rg = es.getExposureCompensationRange();
            ret.put("expMin", rg.getLower().intValue());
            ret.put("expMax", rg.getUpper().intValue());
            ret.put("expStep", es.getExposureCompensationStep().doubleValue());
            call.resolve(ret);
        } catch (Throwable e) {
            removePreview();
            call.reject("Camera start failed: " + e);
        }
    }

    @PluginMethod
    public void start(PluginCall call) {
        if (getPermissionState("camera") != PermissionState.GRANTED) {
            requestPermissionForAlias("camera", call, "permResult");
            return;
        }
        doStart(call);
    }

    @PermissionCallback
    private void permResult(PluginCall call) {
        if (getPermissionState("camera") == PermissionState.GRANTED) {
            doStart(call);
        } else {
            call.reject("Camera permission denied");
        }
    }

    private void doStart(final PluginCall call) {
        final int x = call.getInt("x", 0);
        final int y = call.getInt("y", 0);
        final int w = call.getInt("w", 100);
        final int h = call.getInt("h", 100);
        final int r = call.getInt("r", 0);
        final boolean front = "front".equals(call.getString("facing", "back"));
        final String mode = call.getString("mode", modeNow);
        final String quality = call.getString("quality", qualityNow);

        getActivity().runOnUiThread(() -> {
            try {
                View web = getBridge().getWebView();
                ViewGroup parent = (ViewGroup) web.getParent();
                parent.setBackgroundColor(Color.parseColor("#05080c"));
                web.setBackgroundColor(Color.TRANSPARENT);

                if (previewView == null) {
                    previewView = new PreviewView(getContext());
                    previewView.setImplementationMode(PreviewView.ImplementationMode.COMPATIBLE);
                    previewView.setScaleType(PreviewView.ScaleType.FILL_CENTER);
                    previewView.setBackgroundColor(Color.BLACK);
                    previewView.setOutlineProvider(new ViewOutlineProvider() {
                        @Override
                        public void getOutline(View view, Outline outline) {
                            outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), r);
                        }
                    });
                    previewView.setClipToOutline(true);
                    parent.addView(previewView, 0, new ViewGroup.LayoutParams(w, h));
                } else {
                    resize(w, h);
                }
                previewView.setX(x + web.getLeft());
                previewView.setY(y + web.getTop());

                final ListenableFuture<ProcessCameraProvider> future = ProcessCameraProvider.getInstance(getContext());
                future.addListener(() -> {
                    try {
                        provider = future.get();
                        bindCamera(call, front, mode, quality);
                    } catch (Throwable e) {
                        removePreview();
                        call.reject("Camera start failed: " + e);
                    }
                }, ContextCompat.getMainExecutor(getContext()));
            } catch (Throwable e) {
                removePreview();
                call.reject("Preview failed: " + e);
            }
        });
    }

    @PluginMethod
    public void updateStamp(final PluginCall call) {
        try {
            stampRenderer.updateState(
                call.getString("title", ""),
                call.getString("countryCode", ""),
                call.getString("address", ""),
                call.getString("note", ""),
                call.getString("customText", ""),
                call.getString("orgName", ""),
                call.getString("dateFmt", "dmy"),
                call.getString("dirStyle", "full"),
                call.getString("cmpTheme", "light"),
                call.getBoolean("hasPos", false),
                call.getDouble("lat", 0.0),
                call.getDouble("lon", 0.0),
                call.getBoolean("hasBearing", false),
                call.getDouble("bearing", 0.0),
                call.getInt("compassAcc", 3),
                call.getString("mapBase64", null),
                call.getDouble("mapOx", 0.0),
                call.getDouble("mapOy", 0.0),
                call.getDouble("mapSw", 300.0),
                call.getString("mapAttr", "Esri"),
                call.getString("orgLogoBase64", null),
                call.getBoolean("showStamp", true),
                call.getBoolean("showPlace", true),
                call.getBoolean("showAddress", true),
                call.getBoolean("showCoords", true),
                call.getBoolean("showDate", true),
                call.getBoolean("showMap", true),
                call.getBoolean("showQr", true),
                call.getBoolean("showFov", true),
                call.getBoolean("showMag", true),
                call.getBoolean("showCountry", true),
                call.getBoolean("showGmt", true),
                call.getBoolean("showBearing", true),
                call.getBoolean("showOrgName", true),
                call.getBoolean("showOrgLogo", true),
                call.getBoolean("showSigned", false),
                call.getBoolean("showAppMark", false),
                call.getBoolean("showCustom", true)
            );
            call.resolve();
        } catch (Throwable e) {
            call.reject("Stamp update failed: " + e);
        }
    }

    @PluginMethod
    public void setZoom(final PluginCall call) {
        final Double ratio = call.getDouble("ratio", 1.0);
        if (camera == null) {
            call.reject("Camera not started");
            return;
        }
        getActivity().runOnUiThread(() -> {
            try {
                camera.getCameraControl().setZoomRatio(ratio.floatValue());
                call.resolve();
            } catch (Throwable e) {
                call.reject("Zoom failed: " + e);
            }
        });
    }

    @PluginMethod
    public void capture(final PluginCall call) {
        if (imageCapture == null) {
            call.reject("Photo capture not active");
            return;
        }
        final int rot = call.getInt("rotation", 0);
        final File out = new File(getContext().getCacheDir(), "cap_" + System.currentTimeMillis() + ".jpg");
        final ImageCapture.OutputFileOptions opts = new ImageCapture.OutputFileOptions.Builder(out).build();
        getActivity().runOnUiThread(() -> {
            try {
                imageCapture.setTargetRotation(toSurfaceRotation(rot));
                imageCapture.takePicture(
                    opts,
                    ContextCompat.getMainExecutor(getContext()),
                    new ImageCapture.OnImageSavedCallback() {
                        @Override
                        public void onImageSaved(@NonNull ImageCapture.OutputFileResults results) {
                            JSObject ret = new JSObject();
                            ret.put("path", out.getAbsolutePath());
                            call.resolve(ret);
                        }

                        @Override
                        public void onError(@NonNull ImageCaptureException e) {
                            call.reject("Capture failed: " + e);
                        }
                    }
                );
            } catch (Throwable e) {
                call.reject("Capture failed: " + e);
            }
        });
    }

    @PluginMethod
    public void startRecording(final PluginCall call) {
        if (videoCapture == null) {
            call.reject("Video mode not active");
            return;
        }
        if (activeRecording != null) {
            call.reject("Already recording");
            return;
        }
        final boolean wantAudio = call.getBoolean("audio", true);
        if (wantAudio && getPermissionState("audio") != PermissionState.GRANTED) {
            requestPermissionForAlias("audio", call, "audioPermResult");
            return;
        }
        doStartRecording(call, wantAudio);
    }

    @PermissionCallback
    private void audioPermResult(PluginCall call) {
        boolean granted = getPermissionState("audio") == PermissionState.GRANTED;
        doStartRecording(call, granted);
    }

    private String makeVideoPoster(Uri uri) {
        MediaMetadataRetriever mmr = new MediaMetadataRetriever();
        try {
            mmr.setDataSource(getContext(), uri);
            Bitmap frame = mmr.getFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
            if (frame == null) return "";
            int w = frame.getWidth();
            int h = frame.getHeight();
            float k = Math.min(1f, 480f / Math.max(w, h));
            Bitmap scaled = Bitmap.createScaledBitmap(frame, Math.max(1, Math.round(w * k)), Math.max(1, Math.round(h * k)), true);
            if (scaled != frame) frame.recycle();
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            scaled.compress(Bitmap.CompressFormat.JPEG, 76, bos);
            scaled.recycle();
            return "data:image/jpeg;base64," + Base64.encodeToString(bos.toByteArray(), Base64.NO_WRAP);
        } catch (Throwable ignored) {
            return "";
        } finally {
            try {
                mmr.release();
            } catch (Throwable ignored) {
            }
        }
    }

    @SuppressLint("MissingPermission")
    private void doStartRecording(final PluginCall call, final boolean useAudio) {
        final int rot = call.getInt("rotation", 0);
        final String name = call.getString("name", "GeoCam_" + System.currentTimeMillis() + ".mp4");
        recordingName = name;
        recordingAudioActual = useAudio && getPermissionState("audio") == PermissionState.GRANTED;
        recordingPaused = false;
        lastStatusEmitMs = 0L;

        getActivity().runOnUiThread(() -> {
            try {
                if (videoCapture == null) {
                    call.reject("Video mode not active");
                    return;
                }
                videoCapture.setTargetRotation(toSurfaceRotation(rot));

                ContentValues cv = new ContentValues();
                cv.put(MediaStore.Video.Media.DISPLAY_NAME, name);
                cv.put(MediaStore.Video.Media.MIME_TYPE, "video/mp4");
                cv.put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/GeoCam");

                MediaStoreOutputOptions opts = new MediaStoreOutputOptions.Builder(
                    getContext().getContentResolver(),
                    MediaStore.Video.Media.EXTERNAL_CONTENT_URI
                ).setContentValues(cv).build();

                PendingRecording pending = videoCapture.getOutput().prepareRecording(getContext(), opts);
                if (recordingAudioActual) {
                    pending = pending.withAudioEnabled();
                }

                final boolean[] callDone = { false };
                activeRecording = pending.start(ContextCompat.getMainExecutor(getContext()), event -> {
                    if (event instanceof VideoRecordEvent.Start) {
                        JSObject ev = new JSObject();
                        ev.put("type", "started");
                        ev.put("audio", recordingAudioActual);
                        ev.put("overlay", overlayActive);
                        notifyListeners("videoEvent", ev);
                        if (!callDone[0]) {
                            callDone[0] = true;
                            JSObject ret = new JSObject();
                            ret.put("started", true);
                            ret.put("audio", recordingAudioActual);
                            ret.put("overlay", overlayActive);
                            ret.put("name", recordingName);
                            call.resolve(ret);
                        }
                    } else if (event instanceof VideoRecordEvent.Pause) {
                        recordingPaused = true;
                        JSObject ev = new JSObject();
                        ev.put("type", "paused");
                        notifyListeners("videoEvent", ev);
                    } else if (event instanceof VideoRecordEvent.Resume) {
                        recordingPaused = false;
                        JSObject ev = new JSObject();
                        ev.put("type", "resumed");
                        notifyListeners("videoEvent", ev);
                    } else if (event instanceof VideoRecordEvent.Status) {
                        long now = System.currentTimeMillis();
                        if (now - lastStatusEmitMs >= 450L) {
                            lastStatusEmitMs = now;
                            VideoRecordEvent.Status st = (VideoRecordEvent.Status) event;
                            JSObject ev = new JSObject();
                            ev.put("type", "status");
                            ev.put("durationMs", st.getRecordingStats().getRecordedDurationNanos() / 1_000_000L);
                            ev.put("bytes", st.getRecordingStats().getNumBytesRecorded());
                            ev.put("paused", recordingPaused);
                            notifyListeners("videoEvent", ev);
                        }
                    } else if (event instanceof VideoRecordEvent.Finalize) {
                        VideoRecordEvent.Finalize fin = (VideoRecordEvent.Finalize) event;
                        activeRecording = null;
                        recordingPaused = false;
                        Uri outUri = fin.getOutputResults().getOutputUri();
                        long durMs = fin.getRecordingStats().getRecordedDurationNanos() / 1_000_000L;
                        long bytes = fin.getRecordingStats().getNumBytesRecorded();
                        boolean hasErr = fin.hasError();
                        int errCode = fin.getError();
                        String errMsg = fin.getCause() != null ? String.valueOf(fin.getCause()) : "";
                        if (!callDone[0] && hasErr) {
                            callDone[0] = true;
                            call.reject("Recording failed (code " + errCode + "): " + errMsg);
                        }
                        new Thread(() -> {
                            String poster = (outUri != null && !Uri.EMPTY.equals(outUri)) ? makeVideoPoster(outUri) : "";
                            JSObject ev = new JSObject();
                            ev.put("type", "finalized");
                            ev.put("uri", outUri != null ? outUri.toString() : "");
                            ev.put("folder", Environment.DIRECTORY_MOVIES + "/GeoCam");
                            ev.put("name", recordingName);
                            ev.put("durationMs", durMs);
                            ev.put("bytes", bytes);
                            ev.put("poster", poster);
                            ev.put("audio", recordingAudioActual);
                            ev.put("overlay", overlayActive);
                            if (hasErr) {
                                ev.put("errorCode", errCode);
                                ev.put("error", errMsg);
                            }
                            notifyListeners("videoEvent", ev);
                        }).start();
                    }
                });
            } catch (Throwable e) {
                activeRecording = null;
                recordingPaused = false;
                call.reject("Start recording failed: " + e);
            }
        });
    }

    @PluginMethod
    public void stopRecording(final PluginCall call) {
        getActivity().runOnUiThread(() -> {
            try {
                if (activeRecording != null) {
                    Recording r = activeRecording;
                    activeRecording = null;
                    recordingPaused = false;
                    r.stop();
                }
                call.resolve();
            } catch (Throwable e) {
                call.reject("Stop recording failed: " + e);
            }
        });
    }

    @PluginMethod
    public void pauseRecording(final PluginCall call) {
        getActivity().runOnUiThread(() -> {
            try {
                if (activeRecording != null) {
                    activeRecording.pause();
                }
                call.resolve();
            } catch (Throwable e) {
                call.reject("Pause failed: " + e);
            }
        });
    }

    @PluginMethod
    public void resumeRecording(final PluginCall call) {
        getActivity().runOnUiThread(() -> {
            try {
                if (activeRecording != null) {
                    activeRecording.resume();
                }
                call.resolve();
            } catch (Throwable e) {
                call.reject("Resume failed: " + e);
            }
        });
    }

    @PluginMethod
    public void setFlash(final PluginCall call) {
        final String mode = call.getString("mode", "off");
        getActivity().runOnUiThread(() -> {
            try {
                if (imageCapture != null) {
                    int fm = "on".equals(mode) ? ImageCapture.FLASH_MODE_ON : "auto".equals(mode) ? ImageCapture.FLASH_MODE_AUTO : ImageCapture.FLASH_MODE_OFF;
                    imageCapture.setFlashMode(fm);
                }
                if (camera != null) {
                    camera.getCameraControl().enableTorch("torch".equals(mode));
                }
            } catch (Throwable ignored) {
            }
            call.resolve();
        });
    }

    @PluginMethod
    public void focus(final PluginCall call) {
        final Double x = call.getDouble("x", 0.0);
        final Double y = call.getDouble("y", 0.0);
        getActivity().runOnUiThread(() -> {
            try {
                if (camera != null && previewView != null) {
                    MeteringPoint pt = previewView.getMeteringPointFactory().createPoint(x.floatValue(), y.floatValue());
                    FocusMeteringAction action = new FocusMeteringAction.Builder(pt, FocusMeteringAction.FLAG_AF | FocusMeteringAction.FLAG_AE)
                        .setAutoCancelDuration(4, TimeUnit.SECONDS)
                        .build();
                    camera.getCameraControl().startFocusAndMetering(action);
                }
            } catch (Throwable ignored) {
            }
            call.resolve();
        });
    }

    @PluginMethod
    public void setExposure(final PluginCall call) {
        final int index = call.getInt("index", 0);
        getActivity().runOnUiThread(() -> {
            try {
                if (camera == null) {
                    call.reject("Camera not started");
                    return;
                }
                ExposureState es = camera.getCameraInfo().getExposureState();
                if (!es.isExposureCompensationSupported()) {
                    call.reject("Exposure control is not supported by this camera");
                    return;
                }
                Range<Integer> rg = es.getExposureCompensationRange();
                final int idx = Math.max(rg.getLower(), Math.min(rg.getUpper(), index));
                final ListenableFuture<Integer> f = camera.getCameraControl().setExposureCompensationIndex(idx);
                f.addListener(() -> {
                    try {
                        f.get();
                    } catch (Throwable e) {
                        if (String.valueOf(e).contains("Cancel")) {
                            return;
                        }
                        try {
                            Camera2CameraControl.from(camera.getCameraControl()).setCaptureRequestOptions(
                                new CaptureRequestOptions.Builder()
                                    .setCaptureRequestOption(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION, Integer.valueOf(idx))
                                    .build()
                            );
                        } catch (Throwable e2) {
                            JSObject o = new JSObject();
                            o.put("message", "Exposure failed: " + e + " / " + e2);
                            notifyListeners("camerr", o);
                        }
                    }
                }, ContextCompat.getMainExecutor(getContext()));
                JSObject ret = new JSObject();
                ret.put("requested", idx);
                call.resolve(ret);
            } catch (Throwable e) {
                call.reject("Exposure failed: " + e);
            }
        });
    }

    @PluginMethod
    public void status(final PluginCall call) {
        getActivity().runOnUiThread(() -> {
            JSObject o = new JSObject();
            try {
                o.put("started", camera != null);
                o.put("mode", modeNow);
                o.put("quality", qualityNow);
                o.put("recording", activeRecording != null);
                o.put("paused", recordingPaused);
                o.put("videoOverlay", overlayActive);
                o.put("hasVideoCapture", videoCapture != null);
                if (camera != null) {
                    ZoomState zs = camera.getCameraInfo().getZoomState().getValue();
                    if (zs != null) {
                        o.put("zoom", zs.getZoomRatio());
                        o.put("zoomMin", zs.getMinZoomRatio());
                        o.put("zoomMax", zs.getMaxZoomRatio());
                    }
                    o.put("expIndex", camera.getCameraInfo().getExposureState().getExposureCompensationIndex());
                    Integer ts = camera.getCameraInfo().getTorchState().getValue();
                    o.put("torch", ts != null && ts == TorchState.ON);
                    o.put("facing", frontNow ? "front" : "back");
                    o.put("sensorRotation", camera.getCameraInfo().getSensorRotationDegrees());
                    o.put("hasFlash", camera.getCameraInfo().hasFlashUnit());
                }
                o.put("preview", previewView != null);
            } catch (Throwable e) {
                o.put("error", String.valueOf(e));
            }
            call.resolve(o);
        });
    }

    @PluginMethod
    public void layout(final PluginCall call) {
        final int x = call.getInt("x", 0);
        final int y = call.getInt("y", 0);
        final int w = call.getInt("w", 100);
        final int h = call.getInt("h", 100);
        getActivity().runOnUiThread(() -> {
            try {
                if (previewView != null) {
                    View web = getBridge().getWebView();
                    resize(w, h);
                    previewView.setX(x + web.getLeft());
                    previewView.setY(y + web.getTop());
                    previewView.requestLayout();
                }
            } catch (Throwable ignored) {
            }
            call.resolve();
        });
    }

    @Override
    protected void handleOnDestroy() {
        stopActiveRecordingQuietly();
        try {
            if (provider != null) provider.unbindAll();
        } catch (Throwable ignored) {
        }
        shutdownOverlayThread();
    }

    @PluginMethod
    public void stop(final PluginCall call) {
        getActivity().runOnUiThread(() -> {
            stopActiveRecordingQuietly();
            try {
                if (provider != null) provider.unbindAll();
                removePreview();
            } catch (Throwable ignored) {
            }
            call.resolve();
        });
    }
}
