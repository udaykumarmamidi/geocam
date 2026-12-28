package com.geocam.app;

import android.Manifest;
import android.annotation.SuppressLint;
import android.content.Context;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.location.GnssStatus;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import com.getcapacitor.JSObject;
import com.getcapacitor.PermissionState;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;
import com.getcapacitor.annotation.Permission;
import com.getcapacitor.annotation.PermissionCallback;

@CapacitorPlugin(
    name = "Gnss",
    permissions = {
        @Permission(
            strings = { Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION },
            alias = "location"
        )
    }
)
public class GnssPlugin extends Plugin {

    private LocationManager lm;
    private GnssStatus.Callback statusCb;
    private LocationListener gpsListener;
    private LocationListener netListener;
    private SensorManager sm;
    private Sensor rotSensor;
    private Sensor accelSensor;
    private Sensor magSensor;
    private SensorEventListener compassListener;
    private final float[] lastAccel = new float[3];
    private final float[] lastMag = new float[3];
    private boolean hasAccel = false;
    private boolean hasMag = false;
    private boolean usingUprightMode = true;
    private float lastHeading = -999f;
    private float smoothHeadingSin = 0f;
    private float smoothHeadingCos = 1f;
    private boolean headingInited = false;
    private int compassAcc = SensorManager.SENSOR_STATUS_ACCURACY_HIGH;
    private long lastHeadingEmitMs = 0L;

    @PluginMethod
    public void start(PluginCall call) {
        if (getPermissionState("location") != PermissionState.GRANTED) {
            requestPermissionForAlias("location", call, "permResult");
            return;
        }
        doStart(call);
    }

    @PermissionCallback
    private void permResult(PluginCall call) {
        if (getPermissionState("location") == PermissionState.GRANTED) {
            doStart(call);
        } else {
            call.reject("Location permission denied");
        }
    }

    private LocationListener makeListener(final String provider) {
        return new LocationListener() {
            @Override
            public void onLocationChanged(@NonNull Location l) {
                JSObject o = new JSObject();
                o.put("lat", l.getLatitude());
                o.put("lon", l.getLongitude());
                o.put("acc", (double) (l.hasAccuracy() ? l.getAccuracy() : 9999f));
                if (l.hasAltitude()) {
                    o.put("alt", l.getAltitude());
                }
                if (l.hasBearing()) {
                    o.put("bearing", (double) l.getBearing());
                }
                o.put("provider", provider);
                notifyListeners("loc", o);
            }
        };
    }

    @SuppressLint("MissingPermission")
    private void doStart(final PluginCall call) {
        getActivity().runOnUiThread(() -> {
            try {
                stopInternal();
                lm = (LocationManager) getContext().getSystemService(Context.LOCATION_SERVICE);
                if (lm == null) {
                    call.reject("No location service");
                    return;
                }
                statusCb = new GnssStatus.Callback() {
                    @Override
                    public void onSatelliteStatusChanged(@NonNull GnssStatus s) {
                        emitStatus(s);
                    }
                };
                lm.registerGnssStatusCallback(ContextCompat.getMainExecutor(getContext()), statusCb);
                if (lm.getAllProviders().contains(LocationManager.GPS_PROVIDER)) {
                    gpsListener = makeListener("gps");
                    lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, ContextCompat.getMainExecutor(getContext()), gpsListener);
                }
                if (lm.getAllProviders().contains(LocationManager.NETWORK_PROVIDER)) {
                    netListener = makeListener("network");
                    lm.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 2000L, 0f, ContextCompat.getMainExecutor(getContext()), netListener);
                }
                try {
                    sm = (SensorManager) getContext().getSystemService(Context.SENSOR_SERVICE);
                    if (sm != null) {
                        headingInited = false;
                        lastHeading = -999f;
                        hasAccel = false;
                        hasMag = false;
                        usingUprightMode = true;
                        rotSensor = sm.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR);
                        if (rotSensor == null) {
                            rotSensor = sm.getDefaultSensor(Sensor.TYPE_GEOMAGNETIC_ROTATION_VECTOR);
                        }
                        final float[] rm = new float[9];
                        compassListener = new SensorEventListener() {
                            @Override
                            public void onSensorChanged(SensorEvent event) {
                                try {
                                    boolean gotRm = false;
                                    int t = event.sensor.getType();
                                    if (t == Sensor.TYPE_ROTATION_VECTOR || t == Sensor.TYPE_GEOMAGNETIC_ROTATION_VECTOR) {
                                        SensorManager.getRotationMatrixFromVector(rm, event.values);
                                        gotRm = true;
                                    } else if (t == Sensor.TYPE_ACCELEROMETER) {
                                        float a = 0.25f;
                                        for (int i = 0; i < 3; i++) {
                                            lastAccel[i] = hasAccel ? (lastAccel[i] * (1f - a) + event.values[i] * a) : event.values[i];
                                        }
                                        hasAccel = true;
                                        if (hasMag) gotRm = SensorManager.getRotationMatrix(rm, null, lastAccel, lastMag);
                                    } else if (t == Sensor.TYPE_MAGNETIC_FIELD) {
                                        float a = 0.20f;
                                        for (int i = 0; i < 3; i++) {
                                            lastMag[i] = hasMag ? (lastMag[i] * (1f - a) + event.values[i] * a) : event.values[i];
                                        }
                                        hasMag = true;
                                        if (hasAccel) gotRm = SensorManager.getRotationMatrix(rm, null, lastAccel, lastMag);
                                    }
                                    if (!gotRm) return;

                                    // Hysteresis between upright camera mode (-Z back lens forward)
                                    // and flat table mode (+Y top edge forward) using |rm[8]| = |dot(+Z, Up)|.
                                    // Direct 3D horizontal vector projection avoids ALL Euler gimbal-lock
                                    // West <-> East 180-degree flips at any pitch or landscape tilt!
                                    float absZUp = Math.abs(rm[8]);
                                    if (usingUprightMode && absZUp > 0.78f) {
                                        usingUprightMode = false;
                                    } else if (!usingUprightMode && absZUp < 0.62f) {
                                        usingUprightMode = true;
                                    }
                                    float east, north;
                                    if (usingUprightMode) {
                                        // Back camera ray (-Z) projected onto horizontal (East, North) plane
                                        east = -rm[2];
                                        north = -rm[5];
                                    } else {
                                        // Phone top edge (+Y) projected onto horizontal (East, North) plane
                                        east = rm[1];
                                        north = rm[4];
                                    }
                                    float hLen = (float) Math.hypot(east, north);
                                    if (hLen < 0.15f) return;

                                    float rawDeg = (float) Math.toDegrees(Math.atan2(east, north));
                                    if (rawDeg < 0f) rawDeg += 360f;
                                    double rad = Math.toRadians(rawDeg);
                                    if (!headingInited) {
                                        smoothHeadingSin = (float) Math.sin(rad);
                                        smoothHeadingCos = (float) Math.cos(rad);
                                        headingInited = true;
                                    } else {
                                        // Adaptive circular low-pass filter: steady when still, responsive when turning
                                        float curSmooth = (float) Math.toDegrees(Math.atan2(smoothHeadingSin, smoothHeadingCos));
                                        if (curSmooth < 0f) curSmooth += 360f;
                                        float turnDiff = Math.abs(rawDeg - curSmooth);
                                        if (turnDiff > 180f) turnDiff = 360f - turnDiff;
                                        float alpha = turnDiff >= 15f ? 0.22f : 0.08f;
                                        smoothHeadingSin = smoothHeadingSin * (1f - alpha) + (float) Math.sin(rad) * alpha;
                                        smoothHeadingCos = smoothHeadingCos * (1f - alpha) + (float) Math.cos(rad) * alpha;
                                    }
                                    float deg = (float) Math.toDegrees(Math.atan2(smoothHeadingSin, smoothHeadingCos));
                                    if (deg < 0f) deg += 360f;

                                    long now = System.currentTimeMillis();
                                    float diff = Math.abs(deg - lastHeading);
                                    if (diff > 180f) diff = 360f - diff;
                                    if (lastHeading < 0f || (diff >= 1.0f && now - lastHeadingEmitMs >= 80L) || now - lastHeadingEmitMs >= 400L) {
                                        lastHeadingEmitMs = now;
                                        lastHeading = deg;
                                        JSObject ho = new JSObject();
                                        ho.put("deg", Math.round(deg * 10.0) / 10.0);
                                        ho.put("acc", compassAcc);
                                        notifyListeners("heading", ho);
                                    }
                                } catch (Throwable ignored) {
                                }
                            }
                            @Override
                            public void onAccuracyChanged(Sensor sensor, int accuracy) {
                                int t = sensor.getType();
                                if (t == Sensor.TYPE_ROTATION_VECTOR || t == Sensor.TYPE_GEOMAGNETIC_ROTATION_VECTOR || t == Sensor.TYPE_MAGNETIC_FIELD) {
                                    compassAcc = accuracy;
                                }
                            }
                        };
                        if (rotSensor != null) {
                            sm.registerListener(compassListener, rotSensor, SensorManager.SENSOR_DELAY_GAME);
                        } else {
                            accelSensor = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
                            magSensor = sm.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD);
                            if (accelSensor != null && magSensor != null) {
                                sm.registerListener(compassListener, accelSensor, SensorManager.SENSOR_DELAY_GAME);
                                sm.registerListener(compassListener, magSensor, SensorManager.SENSOR_DELAY_GAME);
                            }
                        }
                    }
                } catch (Throwable ignored) {
                }
                call.resolve();
            } catch (Throwable e) {
                call.reject("GNSS start failed: " + e);
            }
        });
    }

    private void emitStatus(GnssStatus s) {
        int n = s.getSatelliteCount();
        int used = 0;
        int cn0n = 0;
        double cn0sum = 0;
        boolean dual = false;
        int[] vis = new int[8];
        int[] usd = new int[8];
        for (int i = 0; i < n; i++) {
            int c = s.getConstellationType(i);
            if (c < 0 || c > 7) c = 0;
            vis[c]++;
            if (s.usedInFix(i)) {
                usd[c]++;
                used++;
                cn0sum += s.getCn0DbHz(i);
                cn0n++;
            }
            if (s.hasCarrierFrequencyHz(i)) {
                float f = s.getCarrierFrequencyHz(i);
                if (f > 1.17e9f && f < 1.185e9f) dual = true;
            }
        }
        String[] names = { "UNKNOWN", "GPS", "SBAS", "GLONASS", "QZSS", "BEIDOU", "GALILEO", "IRNSS" };
        JSObject c = new JSObject();
        for (int k = 1; k < 8; k++) {
            if (vis[k] > 0) {
                JSObject e = new JSObject();
                e.put("vis", vis[k]);
                e.put("used", usd[k]);
                c.put(names[k], e);
            }
        }
        JSObject o = new JSObject();
        o.put("visible", n);
        o.put("used", used);
        o.put("dual", dual);
        o.put("cn0", cn0n > 0 ? cn0sum / cn0n : 0.0);
        o.put("c", c);
        notifyListeners("gnss", o);
    }

    @SuppressLint("MissingPermission")
    private void stopInternal() {
        try {
            if (lm != null) {
                if (statusCb != null) lm.unregisterGnssStatusCallback(statusCb);
                if (gpsListener != null) lm.removeUpdates(gpsListener);
                if (netListener != null) lm.removeUpdates(netListener);
            }
            if (sm != null && compassListener != null) {
                sm.unregisterListener(compassListener);
            }
        } catch (Throwable ignored) {
        }
        statusCb = null;
        gpsListener = null;
        netListener = null;
        compassListener = null;
    }

    @SuppressLint("MissingPermission")
    @PluginMethod
    public void status(final PluginCall call) {
        JSObject o = new JSObject();
        try {
            LocationManager m = (LocationManager) getContext().getSystemService(Context.LOCATION_SERVICE);
            o.put("running", statusCb != null);
            o.put("gpsEnabled", m != null && m.isProviderEnabled(LocationManager.GPS_PROVIDER));
            o.put("networkEnabled", m != null && m.isProviderEnabled(LocationManager.NETWORK_PROVIDER));
            o.put("hasGpsProvider", m != null && m.getAllProviders().contains(LocationManager.GPS_PROVIDER));
        } catch (Throwable e) {
            o.put("error", String.valueOf(e));
        }
        call.resolve(o);
    }

    @PluginMethod
    public void stop(final PluginCall call) {
        getActivity().runOnUiThread(() -> {
            stopInternal();
            call.resolve();
        });
    }

    @Override
    protected void handleOnDestroy() {
        stopInternal();
    }
}
