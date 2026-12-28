package com.geocam.app;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.util.Base64;
import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;

/**
 * Renders the GeoCam bottom overlay banner + enhanced floating compass dial:
 * - Left: 1:1 satellite/street map thumbnail with optional translucent FOV beam cone,
 *   red pin, and white-outlined source label.
 * - Center (exact order): Place + Flag/ISO badge, short Address (House/Plot, Area, City,
 *   State Pincode), Lat/Long, Today | Date | Time, Organisation/project name,
 *   Custom text below it, and optional per-shot Note.
 * - Right: 1:1 white rounded QR code linking to Google Maps (?q=lat,lon).
 * - Above QR: circular N/E/S/W compass dial (Light/Dark theme, 30° ticks, active letter
 *   highlight, red/blue needle, calibration dot) + optional direction pill badge.
 */
public class StampOverlayRenderer {

    public static final class StampState {
        public final String title;
        public final String countryCode;
        public final String address;
        public final String note;
        public final String customText;
        public final String orgName;
        public final String dateFmt;  // "phone" | "dmy" | "mdy" | "ymd"
        public final String dirStyle; // "dial" | "short" | "full" | "facing" | "precision"
        public final String cmpTheme; // "light" | "dark"
        public final boolean hasPos;
        public final double lat;
        public final double lon;
        public final boolean hasBearing;
        public final double bearing;
        public final int compassAcc;
        public final Bitmap mapBitmap;
        public final double mapOx;
        public final double mapOy;
        public final double mapSw;
        public final String mapAttr;
        public final Bitmap orgLogo;

        public final boolean showStamp;
        public final boolean showPlace;
        public final boolean showAddress;
        public final boolean showCoords;
        public final boolean showDate;
        public final boolean showMap;
        public final boolean showQr;
        public final boolean showFov;
        public final boolean showMag;
        public final boolean showCountry;
        public final boolean showGmt;
        public final boolean showBearing;
        public final boolean showOrgName;
        public final boolean showOrgLogo;
        public final boolean showSigned;
        public final boolean showAppMark;
        public final boolean showCustom;

        public StampState(
            String title,
            String countryCode,
            String address,
            String note,
            String customText,
            String orgName,
            String dateFmt,
            String dirStyle,
            String cmpTheme,
            boolean hasPos,
            double lat,
            double lon,
            boolean hasBearing,
            double bearing,
            int compassAcc,
            Bitmap mapBitmap,
            double mapOx,
            double mapOy,
            double mapSw,
            String mapAttr,
            Bitmap orgLogo,
            boolean showStamp,
            boolean showPlace,
            boolean showAddress,
            boolean showCoords,
            boolean showDate,
            boolean showMap,
            boolean showQr,
            boolean showFov,
            boolean showMag,
            boolean showCountry,
            boolean showGmt,
            boolean showBearing,
            boolean showOrgName,
            boolean showOrgLogo,
            boolean showSigned,
            boolean showAppMark,
            boolean showCustom
        ) {
            this.title = trimOrEmpty(title);
            this.countryCode = trimOrEmpty(countryCode).toUpperCase(Locale.US);
            this.address = trimOrEmpty(address);
            this.note = trimOrEmpty(note);
            this.customText = trimOrEmpty(customText);
            this.orgName = trimOrEmpty(orgName);
            this.dateFmt = (dateFmt == null || dateFmt.isEmpty()) ? "dmy" : dateFmt;
            this.dirStyle = (dirStyle == null || dirStyle.isEmpty()) ? "full" : dirStyle;
            this.cmpTheme = "dark".equals(cmpTheme) ? "dark" : "light";
            this.hasPos = hasPos;
            this.lat = lat;
            this.lon = lon;
            this.hasBearing = hasBearing;
            this.bearing = bearing;
            this.compassAcc = compassAcc;
            this.mapBitmap = mapBitmap;
            this.mapOx = mapOx;
            this.mapOy = mapOy;
            this.mapSw = mapSw > 0 ? mapSw : 300.0;
            this.mapAttr = (mapAttr == null || mapAttr.isEmpty()) ? "Esri" : mapAttr;
            this.orgLogo = orgLogo;
            this.showStamp = showStamp;
            this.showPlace = showPlace;
            this.showAddress = showAddress;
            this.showCoords = showCoords;
            this.showDate = showDate;
            this.showMap = showMap;
            this.showQr = showQr;
            this.showFov = showFov;
            this.showMag = showMag;
            this.showCountry = showCountry;
            this.showGmt = showGmt;
            this.showBearing = showBearing;
            this.showOrgName = showOrgName;
            this.showOrgLogo = showOrgLogo;
            this.showSigned = showSigned;
            this.showAppMark = showAppMark;
            this.showCustom = showCustom;
        }

        private static String trimOrEmpty(String s) {
            return s == null ? "" : s.trim();
        }
    }

    private volatile StampState state = new StampState(
        "", "", "", "", "", "", "dmy", "full", "light",
        false, 0, 0, false, 0, 3,
        null, 0, 0, 300, "Esri", null,
        true, true, true, true, true, true, true, true, true,
        true, true, true, true, true, false, false, true
    );

    private final Paint barPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint badgePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint badgeTextPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint greenPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint amberPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mapBgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fovPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint qrBgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pinPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pinHolePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mapLogoFill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mapLogoStroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dividerPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bmpPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint qrBmpPaint = new Paint();

    private final Paint cmpRingPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint cmpFacePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint cmpTickPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint cmpTextPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint cmpNorthPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint cmpSouthPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint cmpPivotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint cmpPillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint cmpPillTextPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint flagPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final Typeface boldFace = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD);
    private final Typeface regFace = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL);
    private final SimpleDateFormat dayFmt = new SimpleDateFormat("EEEE", Locale.UK);
    private final SimpleDateFormat timeFmt = new SimpleDateFormat("hh:mm a", Locale.UK);
    private final SimpleDateFormat dmyFmt = new SimpleDateFormat("dd/MM/yyyy", Locale.UK);
    private final SimpleDateFormat mdyFmt = new SimpleDateFormat("MM/dd/yyyy", Locale.UK);
    private final SimpleDateFormat ymdFmt = new SimpleDateFormat("yyyy-MM-dd", Locale.UK);
    private final Date reusableDate = new Date();
    private final Path clipPath = new Path();
    private final Path pinPath = new Path();
    private final Path needlePath = new Path();
    private final Path fovPath = new Path();
    private final RectF mapRect = new RectF();
    private final RectF qrRect = new RectF();
    private final RectF dstRect = new RectF();
    private final RectF badgeRect = new RectF();
    private final Rect intSrcRect = new Rect();
    private final QRCodeWriter qrWriter = new QRCodeWriter();

    private Bitmap cachedMap;
    private String cachedMapSig = "";
    private Bitmap cachedLogo;
    private String cachedLogoSig = "";
    private Bitmap cachedQr;
    private String cachedQrUrl = "";

    public StampOverlayRenderer() {
        barPaint.setColor(Color.argb(192, 12, 14, 18));
        barPaint.setStyle(Paint.Style.FILL);

        textPaint.setStyle(Paint.Style.FILL);
        textPaint.setTextAlign(Paint.Align.LEFT);

        badgePaint.setColor(Color.argb(242, 255, 255, 255));
        badgePaint.setStyle(Paint.Style.FILL);

        badgeTextPaint.setColor(Color.rgb(17, 24, 39));
        badgeTextPaint.setTypeface(boldFace);
        badgeTextPaint.setTextAlign(Paint.Align.CENTER);

        greenPaint.setColor(Color.rgb(16, 185, 129));
        greenPaint.setStyle(Paint.Style.FILL);

        amberPaint.setColor(Color.rgb(245, 158, 11));
        amberPaint.setStyle(Paint.Style.FILL);

        mapBgPaint.setColor(Color.rgb(30, 38, 48));
        mapBgPaint.setStyle(Paint.Style.FILL);

        fovPaint.setColor(Color.argb(105, 59, 130, 246));
        fovPaint.setStyle(Paint.Style.FILL);

        qrBgPaint.setColor(Color.WHITE);
        qrBgPaint.setStyle(Paint.Style.FILL);

        pinPaint.setColor(Color.rgb(229, 57, 53));
        pinPaint.setStyle(Paint.Style.FILL);

        pinHolePaint.setColor(Color.rgb(90, 15, 15));
        pinHolePaint.setStyle(Paint.Style.FILL);

        mapLogoFill.setColor(Color.WHITE);
        mapLogoFill.setTypeface(boldFace);
        mapLogoFill.setTextAlign(Paint.Align.CENTER);

        mapLogoStroke.setColor(Color.argb(220, 20, 24, 28));
        mapLogoStroke.setStyle(Paint.Style.STROKE);
        mapLogoStroke.setStrokeJoin(Paint.Join.ROUND);
        mapLogoStroke.setTypeface(boldFace);
        mapLogoStroke.setTextAlign(Paint.Align.CENTER);

        dividerPaint.setColor(Color.argb(46, 255, 255, 255));
        dividerPaint.setStrokeWidth(1.5f);

        cmpRingPaint.setStyle(Paint.Style.FILL);
        cmpRingPaint.setShadowLayer(6f, 0f, 2f, Color.argb(115, 0, 0, 0));

        cmpFacePaint.setStyle(Paint.Style.FILL);

        cmpTickPaint.setStyle(Paint.Style.STROKE);
        cmpTickPaint.setStrokeCap(Paint.Cap.ROUND);

        cmpTextPaint.setTypeface(boldFace);
        cmpTextPaint.setTextAlign(Paint.Align.CENTER);

        cmpNorthPaint.setColor(Color.rgb(235, 72, 68));
        cmpNorthPaint.setStyle(Paint.Style.FILL);

        cmpSouthPaint.setColor(Color.rgb(92, 180, 232));
        cmpSouthPaint.setStyle(Paint.Style.FILL);

        cmpPivotPaint.setColor(Color.WHITE);
        cmpPivotPaint.setStyle(Paint.Style.FILL);

        cmpPillPaint.setColor(Color.argb(225, 15, 23, 34));
        cmpPillPaint.setStyle(Paint.Style.FILL);

        cmpPillTextPaint.setColor(Color.WHITE);
        cmpPillTextPaint.setTypeface(boldFace);
        cmpPillTextPaint.setTextAlign(Paint.Align.CENTER);

        flagPaint.setStyle(Paint.Style.FILL);

        qrBmpPaint.setFilterBitmap(false);
        qrBmpPaint.setAntiAlias(false);
    }

    private Bitmap decodeDataUrl(String dataUrl) {
        int comma = dataUrl.indexOf(',');
        byte[] bytes = Base64.decode(comma >= 0 ? dataUrl.substring(comma + 1) : dataUrl, Base64.DEFAULT);
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
    }

    private Bitmap getQrBitmap(String url) {
        if (url == null || url.isEmpty()) return null;
        if (url.equals(cachedQrUrl) && cachedQr != null && !cachedQr.isRecycled()) {
            return cachedQr;
        }
        try {
            Map<EncodeHintType, Object> hints = new EnumMap<>(EncodeHintType.class);
            hints.put(EncodeHintType.ERROR_CORRECTION, ErrorCorrectionLevel.M);
            hints.put(EncodeHintType.MARGIN, 1);
            BitMatrix bm = qrWriter.encode(url, BarcodeFormat.QR_CODE, 240, 240, hints);
            int w = bm.getWidth();
            int h = bm.getHeight();
            int[] pixels = new int[w * h];
            for (int y = 0; y < h; y++) {
                int off = y * w;
                for (int x = 0; x < w; x++) {
                    pixels[off + x] = bm.get(x, y) ? Color.BLACK : Color.WHITE;
                }
            }
            Bitmap bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            bmp.setPixels(pixels, 0, w, 0, 0, w, h);
            cachedQr = bmp;
            cachedQrUrl = url;
            return bmp;
        } catch (Throwable ignored) {
            return null;
        }
    }

    public synchronized void updateState(
        String title,
        String countryCode,
        String address,
        String note,
        String customText,
        String orgName,
        String dateFmt,
        String dirStyle,
        String cmpTheme,
        boolean hasPos,
        double lat,
        double lon,
        boolean hasBearing,
        double bearing,
        int compassAcc,
        String mapBase64,
        double mapOx,
        double mapOy,
        double mapSw,
        String mapAttr,
        String orgLogoBase64,
        boolean showStamp,
        boolean showPlace,
        boolean showAddress,
        boolean showCoords,
        boolean showDate,
        boolean showMap,
        boolean showQr,
        boolean showFov,
        boolean showMag,
        boolean showCountry,
        boolean showGmt,
        boolean showBearing,
        boolean showOrgName,
        boolean showOrgLogo,
        boolean showSigned,
        boolean showAppMark,
        boolean showCustom
    ) {
        Bitmap bmp = cachedMap;
        if (mapBase64 != null) {
            if (mapBase64.isEmpty()) {
                bmp = null;
                cachedMap = null;
                cachedMapSig = "";
            } else {
                String sig = mapBase64.length() + ":" + mapBase64.hashCode();
                if (!sig.equals(cachedMapSig)) {
                    try {
                        Bitmap decoded = decodeDataUrl(mapBase64);
                        if (decoded != null) {
                            bmp = decoded;
                            cachedMap = decoded;
                            cachedMapSig = sig;
                        }
                    } catch (Throwable ignored) {
                    }
                }
            }
        }

        Bitmap logo = cachedLogo;
        if (orgLogoBase64 != null) {
            if (orgLogoBase64.isEmpty()) {
                logo = null;
                cachedLogo = null;
                cachedLogoSig = "";
            } else {
                String sig = orgLogoBase64.length() + ":" + orgLogoBase64.hashCode();
                if (!sig.equals(cachedLogoSig)) {
                    try {
                        Bitmap decoded = decodeDataUrl(orgLogoBase64);
                        if (decoded != null) {
                            logo = decoded;
                            cachedLogo = decoded;
                            cachedLogoSig = sig;
                        }
                    } catch (Throwable ignored) {
                    }
                }
            }
        }

        state = new StampState(
            title, countryCode, address, note, customText, orgName, dateFmt, dirStyle, cmpTheme,
            hasPos, lat, lon, hasBearing, bearing, compassAcc,
            bmp, mapOx, mapOy, mapSw, mapAttr, logo,
            showStamp, showPlace, showAddress, showCoords, showDate, showMap, showQr,
            showFov, showMag, showCountry, showGmt, showBearing,
            showOrgName, showOrgLogo, showSigned, showAppMark, showCustom
        );
    }

    public StampState getState() {
        return state;
    }

    private String formatTodayDateTime(String fmt, boolean showGmt) {
        reusableDate.setTime(System.currentTimeMillis());
        String day = dayFmt.format(reusableDate);
        String datePart;
        if ("mdy".equals(fmt)) {
            datePart = mdyFmt.format(reusableDate);
        } else if ("ymd".equals(fmt)) {
            datePart = ymdFmt.format(reusableDate);
        } else if ("phone".equals(fmt)) {
            datePart = java.text.DateFormat.getDateInstance(java.text.DateFormat.SHORT, Locale.getDefault()).format(reusableDate);
        } else {
            datePart = dmyFmt.format(reusableDate);
        }
        String timePart = timeFmt.format(reusableDate).replace("am", "AM").replace("pm", "PM");
        String out = day + " | " + datePart + " | " + timePart;
        if (showGmt) {
            TimeZone tz = TimeZone.getDefault();
            int offsetMin = tz.getOffset(reusableDate.getTime()) / 60000;
            String sign = offsetMin >= 0 ? "+" : "-";
            int ao = Math.abs(offsetMin);
            out += String.format(Locale.UK, " GMT %s%02d:%02d", sign, ao / 60, ao % 60);
        }
        return out;
    }

    public static String formatDirection(double deg, String style, boolean showMag) {
        if ("dial".equals(style)) return "";
        double d = ((deg % 360.0) + 360.0) % 360.0;
        String unit = showMag ? "°M" : "°";
        long r = Math.round(d) % 360;
        String[] short8 = { "N", "NE", "E", "SE", "S", "SW", "W", "NW" };
        String[] full8 = { "NORTH", "NORTH-EAST", "EAST", "SOUTH-EAST", "SOUTH", "SOUTH-WEST", "WEST", "NORTH-WEST" };
        String[] full16 = {
            "N", "NNE", "NE", "ENE", "E", "ESE", "SE", "SSE",
            "S", "SSW", "SW", "WSW", "W", "WNW", "NW", "NNW"
        };
        int i8 = (int) Math.round(d / 45.0) % 8;
        int i16 = (int) Math.round(d / 22.5) % 16;
        if ("short".equals(style)) return r + unit + " " + short8[i8];
        if ("facing".equals(style)) return "Facing " + full8[i8] + " " + r + unit;
        if ("precision".equals(style)) return full16[i16] + " · " + r + unit;
        return full8[i8] + " · " + r + unit;
    }

    private List<String> wrapText(String text, float maxWidth, Paint paint) {
        List<String> out = new ArrayList<>();
        if (text == null || text.isEmpty()) return out;
        String[] words = text.split("\\s+");
        StringBuilder line = new StringBuilder();
        for (String wd : words) {
            if (wd.isEmpty()) continue;
            String candidate = line.length() == 0 ? wd : line + " " + wd;
            if (paint.measureText(candidate) > maxWidth && line.length() > 0) {
                out.add(line.toString());
                line.setLength(0);
                line.append(wd);
            } else {
                line.setLength(0);
                line.append(candidate);
            }
        }
        if (line.length() > 0) out.add(line.toString());
        return out;
    }

    private void drawMiniFlagOrCode(Canvas canvas, String cc, float x, float cy, float h) {
        if ("IND".equals(cc) || "IN".equals(cc)) {
            float fw = h * 1.48f;
            float fh = h;
            float top = cy - fh / 2f;
            float sh = fh / 3f;
            canvas.save();
            badgeRect.set(x, top, x + fw, top + fh);
            clipPath.reset();
            clipPath.addRoundRect(badgeRect, fh * 0.14f, fh * 0.14f, Path.Direction.CW);
            canvas.clipPath(clipPath);
            flagPaint.setColor(Color.rgb(255, 153, 51));
            canvas.drawRect(x, top, x + fw, top + sh, flagPaint);
            flagPaint.setColor(Color.WHITE);
            canvas.drawRect(x, top + sh, x + fw, top + sh * 2f, flagPaint);
            flagPaint.setColor(Color.rgb(19, 136, 8));
            canvas.drawRect(x, top + sh * 2f, x + fw, top + fh, flagPaint);
            flagPaint.setColor(Color.rgb(0, 0, 128));
            canvas.drawCircle(x + fw / 2f, cy, sh * 0.35f, flagPaint);
            canvas.restore();
            return;
        }
        badgeTextPaint.setTextSize(h * 0.72f);
        float bw = badgeTextPaint.measureText(cc) + h * 0.6f;
        badgeRect.set(x, cy - h * 0.52f, x + bw, cy + h * 0.52f);
        canvas.drawRoundRect(badgeRect, h * 0.22f, h * 0.22f, badgePaint);
        Paint.FontMetrics bfm = badgeTextPaint.getFontMetrics();
        canvas.drawText(cc, badgeRect.centerX(), badgeRect.centerY() - (bfm.ascent + bfm.descent) / 2f, badgeTextPaint);
    }

    private float flagOrCodeWidth(String cc, float h) {
        if ("IND".equals(cc) || "IN".equals(cc)) return h * 1.48f;
        badgeTextPaint.setTextSize(h * 0.72f);
        return badgeTextPaint.measureText(cc) + h * 0.6f;
    }

    private void drawCompassDial(Canvas canvas, float cx, float cy, float radius, double headingDeg, StampState s) {
        boolean dark = "dark".equals(s.cmpTheme);
        cmpRingPaint.setColor(dark ? Color.rgb(45, 212, 191) : Color.rgb(52, 98, 118));
        cmpFacePaint.setColor(dark ? Color.argb(226, 16, 18, 22) : Color.rgb(244, 247, 249));
        int tickCol = dark ? Color.argb(145, 255, 255, 255) : Color.rgb(52, 98, 118);
        int textCol = dark ? Color.rgb(235, 242, 248) : Color.rgb(28, 54, 68);
        int activeCol = Color.rgb(235, 72, 68);

        // Outer ring & dial face
        canvas.drawCircle(cx, cy, radius, cmpRingPaint);
        float faceR = radius * 0.86f;
        canvas.drawCircle(cx, cy, faceR, cmpFacePaint);

        // Degree ring ticks every 30°
        cmpTickPaint.setColor(tickCol);
        for (int a = 0; a < 360; a += 30) {
            boolean major = (a % 90 == 0);
            cmpTickPaint.setStrokeWidth(Math.max(1f, radius * (major ? 0.05f : 0.032f)));
            double rad = Math.toRadians(a);
            float r0 = faceR * (major ? 0.84f : 0.82f);
            float r1 = faceR * 0.96f;
            canvas.drawLine(
                cx + (float) Math.sin(rad) * r0, cy - (float) Math.cos(rad) * r0,
                cx + (float) Math.sin(rad) * r1, cy - (float) Math.cos(rad) * r1,
                cmpTickPaint
            );
        }

        // Highlight nearest active cardinal letter (N=0, E=1, S=2, W=3)
        double norm = ((headingDeg % 360.0) + 360.0) % 360.0;
        int activeIdx = s.hasBearing ? (((int) Math.round(norm / 90.0)) % 4) : -1;

        float ts = radius * 0.34f;
        cmpTextPaint.setTextSize(ts);
        Paint.FontMetrics fm = cmpTextPaint.getFontMetrics();
        float vOff = -(fm.ascent + fm.descent) / 2f;
        float lr = faceR * 0.68f;
        String[] letters = { "N", "E", "S", "W" };
        float[] xs = { cx, cx + lr, cx, cx - lr };
        float[] ys = { cy - lr + vOff, cy + vOff, cy + lr + vOff, cy + vOff };
        for (int i = 0; i < 4; i++) {
            cmpTextPaint.setColor(i == activeIdx ? activeCol : textCol);
            canvas.drawText(letters[i], xs[i], ys[i], cmpTextPaint);
        }

        // Rotating two-tone diamond needle
        canvas.save();
        canvas.translate(cx, cy);
        canvas.rotate((float) norm);
        float nLen = faceR * 0.52f;
        float nWid = faceR * 0.16f;
        needlePath.reset();
        needlePath.moveTo(0f, -nLen);
        needlePath.lineTo(nWid, 0f);
        needlePath.lineTo(-nWid, 0f);
        needlePath.close();
        canvas.drawPath(needlePath, cmpNorthPaint);

        needlePath.reset();
        needlePath.moveTo(0f, nLen);
        needlePath.lineTo(nWid, 0f);
        needlePath.lineTo(-nWid, 0f);
        needlePath.close();
        canvas.drawPath(needlePath, cmpSouthPaint);
        canvas.drawCircle(0f, 0f, faceR * 0.08f, cmpPivotPaint);
        canvas.restore();

        // Low-accuracy amber calibration hint dot on top-right rim
        if (s.compassAcc <= 1) {
            canvas.drawCircle(cx + radius * 0.72f, cy - radius * 0.72f, radius * 0.18f, amberPaint);
        }

        // Optional degree pill hugging the bottom rim
        String lbl = s.hasBearing ? formatDirection(headingDeg, s.dirStyle, s.showMag) : "";
        if (!lbl.isEmpty()) {
            float pts = radius * 0.25f;
            cmpPillTextPaint.setTextSize(pts);
            float pw = cmpPillTextPaint.measureText(lbl) + pts * 1.15f;
            float ph = pts * 1.65f;
            float pTop = cy + radius * 0.80f;
            badgeRect.set(cx - pw / 2f, pTop, cx + pw / 2f, pTop + ph);
            canvas.drawRoundRect(badgeRect, ph / 2f, ph / 2f, cmpPillPaint);
            Paint.FontMetrics pfm = cmpPillTextPaint.getFontMetrics();
            canvas.drawText(lbl, cx, badgeRect.centerY() - (pfm.ascent + pfm.descent) / 2f, cmpPillTextPaint);
        }
    }

    private static final class LineItem {
        final String text;
        final float size;
        final boolean bold;
        final String badge;
        final boolean subtle;

        LineItem(String text, float size, boolean bold, String badge, boolean subtle) {
            this.text = text;
            this.size = size;
            this.bold = bold;
            this.badge = badge;
            this.subtle = subtle;
        }
    }

    public void draw(Canvas canvas, float vw, float vh) {
        StampState s = state;
        if (s == null || !s.showStamp || vw <= 0 || vh <= 0) return;

        float u = Math.min(vw, vh);
        float pad = u * 0.020f;
        float gap = u * 0.018f;
        float sideMax = u * 0.215f;
        boolean drawQr = s.showQr && s.hasPos;
        float tw = s.showMap ? sideMax : 0f;
        float qw = drawQr ? sideMax : 0f;
        float x0 = s.showMap ? (pad + tw + gap) : pad;
        float xRight = drawQr ? (vw - pad - qw - gap) : (vw - pad);
        float mw = xRight - x0;
        if (mw <= 20f) return;

        float f = u * 0.0215f;
        List<LineItem> lines = new ArrayList<>();

        // 1. Place Title + inline Flag / ISO badge
        if (s.showPlace && !s.title.isEmpty()) {
            float ts = f * 1.44f;
            String badge = (s.showCountry && !s.countryCode.isEmpty()) ? s.countryCode : "";
            float badgeReserve = badge.isEmpty() ? 0f : (flagOrCodeWidth(badge, ts * 0.68f) + f * 0.55f);
            textPaint.setTypeface(boldFace);
            textPaint.setTextSize(ts);
            List<String> wl = wrapText(s.title, Math.max(20f, mw - badgeReserve), textPaint);
            for (int i = 0; i < wl.size(); i++) {
                lines.add(new LineItem(wl.get(i), ts, true, (i == wl.size() - 1) ? badge : "", false));
            }
        }

        // 2. Short filtered Address (House/Plot, Area, City, State & Pincode)
        if (s.showAddress && !s.address.isEmpty()) {
            textPaint.setTypeface(regFace);
            textPaint.setTextSize(f * 0.98f);
            for (String l : wrapText(s.address, mw, textPaint)) {
                lines.add(new LineItem(l, f * 0.98f, false, "", false));
            }
        }

        // 3. Latitude & Longitude
        if (s.showCoords) {
            String cl = s.hasPos
                ? String.format(Locale.US, "Lat %.6f° Long %.6f°", s.lat, s.lon)
                : "Location unavailable";
            textPaint.setTypeface(regFace);
            textPaint.setTextSize(f * 0.96f);
            for (String l : wrapText(cl, mw, textPaint)) {
                lines.add(new LineItem(l, f * 0.96f, false, "", false));
            }
        }

        // 4. Today | Date | Time
        if (s.showDate) {
            String ds = formatTodayDateTime(s.dateFmt, s.showGmt);
            textPaint.setTypeface(regFace);
            textPaint.setTextSize(f * 0.96f);
            for (String l : wrapText(ds, mw, textPaint)) {
                lines.add(new LineItem(l, f * 0.96f, false, "", false));
            }
        }

        // 5. Organisation / Project name row BELOW Today|Date|Time
        boolean hasLogo = s.showOrgLogo && s.orgLogo != null && !s.orgLogo.isRecycled();
        boolean hasOrgName = s.showOrgName && !s.orgName.isEmpty();
        boolean hasOrgRow = hasLogo || hasOrgName || s.showSigned || s.showAppMark;
        float orgRowH = hasOrgRow ? (f * 1.48f) : 0f;

        // 6. Custom text (text on every photo/video) BELOW organisation name
        List<LineItem> afterOrg = new ArrayList<>();
        if (s.showCustom && !s.customText.isEmpty()) {
            textPaint.setTypeface(regFace);
            textPaint.setTextSize(f * 0.92f);
            for (String l : wrapText(s.customText, mw, textPaint)) {
                afterOrg.add(new LineItem(l, f * 0.92f, false, "", true));
            }
        }

        // 7. Optional per-shot note
        if (!s.note.isEmpty()) {
            textPaint.setTypeface(regFace);
            textPaint.setTextSize(f * 0.90f);
            for (String l : wrapText("Note : " + s.note, mw, textPaint)) {
                afterOrg.add(new LineItem(l, f * 0.90f, false, "", false));
            }
        }

        if (lines.isEmpty() && !hasOrgRow && afterOrg.isEmpty() && !s.showMap && !drawQr) return;

        float contentH = orgRowH;
        for (LineItem li : lines) contentH += li.size * 1.28f;
        for (LineItem li : afterOrg) contentH += li.size * 1.26f;

        float minInner = (s.showMap || drawQr) ? sideMax : f * 3.0f;
        float innerH = Math.max(minInner, contentH);
        float barH = innerH + pad * 2f;
        float barTop = vh - barH;
        float boxSz = Math.min(innerH, sideMax);
        float boxY = barTop + (barH - boxSz) / 2f;
        float boxRad = boxSz * 0.06f;

        // Full-width bottom dark bar
        canvas.drawRect(0f, barTop, vw, vh, barPaint);

        float y = barTop + (barH - contentH) / 2f;
        textPaint.setShadowLayer(f * 0.14f, 0f, f * 0.04f, Color.argb(170, 0, 0, 0));
        for (LineItem li : lines) {
            float lh = li.size * 1.28f;
            textPaint.setTypeface(li.bold ? boldFace : regFace);
            textPaint.setTextSize(li.size);
            textPaint.setColor(li.bold ? Color.WHITE : Color.rgb(244, 246, 248));
            Paint.FontMetrics fm = textPaint.getFontMetrics();
            float baseline = y + (lh - (fm.descent - fm.ascent)) / 2f - fm.ascent;
            if (!li.text.isEmpty()) canvas.drawText(li.text, x0, baseline, textPaint);
            if (!li.badge.isEmpty()) {
                float twText = li.text.isEmpty() ? 0f : textPaint.measureText(li.text);
                textPaint.clearShadowLayer();
                drawMiniFlagOrCode(canvas, li.badge, x0 + (twText > 0 ? twText + f * 0.42f : 0f), y + lh / 2f, li.size * 0.68f);
                textPaint.setShadowLayer(f * 0.14f, 0f, f * 0.04f, Color.argb(170, 0, 0, 0));
            }
            y += lh;
        }
        textPaint.clearShadowLayer();

        // Organisation / Project row
        if (hasOrgRow) {
            canvas.drawLine(x0, y + f * 0.06f, xRight, y + f * 0.06f, dividerPaint);
            float ox = x0;
            float cy = y + orgRowH / 2f + f * 0.08f;
            if (hasLogo) {
                float ls = f * 1.15f;
                dstRect.set(ox, cy - ls / 2f, ox + ls, cy + ls / 2f);
                canvas.save();
                clipPath.reset();
                clipPath.addRoundRect(dstRect, f * 0.2f, f * 0.2f, Path.Direction.CW);
                canvas.clipPath(clipPath);
                canvas.drawBitmap(s.orgLogo, null, dstRect, bmpPaint);
                canvas.restore();
                ox += ls + f * 0.38f;
            }
            if (hasOrgName) {
                textPaint.setTypeface(boldFace);
                textPaint.setTextSize(f * 0.88f);
                textPaint.setColor(Color.WHITE);
                Paint.FontMetrics fm = textPaint.getFontMetrics();
                canvas.drawText(s.orgName, ox, cy - (fm.ascent + fm.descent) / 2f, textPaint);
                ox += textPaint.measureText(s.orgName) + f * 0.48f;
            }
            if (s.showSigned) {
                badgeTextPaint.setTextSize(f * 0.54f);
                String sg = "SIGNED";
                float bw = badgeTextPaint.measureText(sg) + f * 0.42f;
                float bh = f * 0.80f;
                badgeRect.set(ox, cy - bh / 2f, ox + bw, cy + bh / 2f);
                canvas.drawRoundRect(badgeRect, bh * 0.28f, bh * 0.28f, greenPaint);
                badgeTextPaint.setColor(Color.WHITE);
                Paint.FontMetrics bfm = badgeTextPaint.getFontMetrics();
                canvas.drawText(sg, badgeRect.centerX(), badgeRect.centerY() - (bfm.ascent + bfm.descent) / 2f, badgeTextPaint);
                badgeTextPaint.setColor(Color.rgb(17, 24, 39));
                ox += bw + f * 0.38f;
            }
            if (s.showAppMark) {
                textPaint.setTypeface(regFace);
                textPaint.setTextSize(f * 0.68f);
                textPaint.setColor(Color.argb(190, 255, 255, 255));
                Paint.FontMetrics fm = textPaint.getFontMetrics();
                canvas.drawText("GeoCam", ox, cy - (fm.ascent + fm.descent) / 2f, textPaint);
            }
            y += orgRowH;
        }

        // Text on every photo/video & optional note BELOW organisation name
        textPaint.setShadowLayer(f * 0.12f, 0f, f * 0.03f, Color.argb(160, 0, 0, 0));
        for (LineItem li : afterOrg) {
            float lh = li.size * 1.26f;
            textPaint.setTypeface(regFace);
            textPaint.setTextSize(li.size);
            textPaint.setColor(li.subtle ? Color.rgb(220, 226, 232) : Color.rgb(244, 246, 248));
            Paint.FontMetrics fm = textPaint.getFontMetrics();
            float baseline = y + (lh - (fm.descent - fm.ascent)) / 2f - fm.ascent;
            canvas.drawText(li.text, x0, baseline, textPaint);
            y += lh;
        }
        textPaint.clearShadowLayer();

        // Left: 1:1 satellite/street map thumbnail + optional FOV beam cone
        if (s.showMap) {
            mapRect.set(pad, boxY, pad + boxSz, boxY + boxSz);
            canvas.save();
            clipPath.reset();
            clipPath.addRoundRect(mapRect, boxRad, boxRad, Path.Direction.CW);
            canvas.clipPath(clipPath);
            canvas.drawRect(mapRect, mapBgPaint);

            if (s.mapBitmap != null && !s.mapBitmap.isRecycled()) {
                float bw = s.mapBitmap.getWidth();
                float bh = s.mapBitmap.getHeight();
                double sw = s.mapSw;
                double sh = sw;
                int sx0 = (int) Math.round(s.mapOx - sw / 2.0);
                int sy0 = (int) Math.round(s.mapOy - sh / 2.0);
                int sx1 = (int) Math.round(sx0 + sw);
                int sy1 = (int) Math.round(sy0 + sh);
                if (sx0 < 0) sx0 = 0;
                if (sy0 < 0) sy0 = 0;
                if (sx1 > (int) bw) sx1 = (int) bw;
                if (sy1 > (int) bh) sy1 = (int) bh;
                if (sx1 > sx0 && sy1 > sy0) {
                    intSrcRect.set(sx0, sy0, sx1, sy1);
                    canvas.drawBitmap(s.mapBitmap, intSrcRect, mapRect, bmpPaint);
                }
            }

            float cx = mapRect.centerX();
            float cy = mapRect.centerY();

            // Translucent blue field-of-view beam cone
            if (s.showFov && s.hasBearing) {
                canvas.save();
                canvas.translate(cx, cy);
                canvas.rotate((float) s.bearing);
                float coneLen = boxSz * 0.44f;
                float coneHalfW = boxSz * 0.24f;
                fovPath.reset();
                fovPath.moveTo(0f, 0f);
                fovPath.lineTo(-coneHalfW, -coneLen);
                fovPath.lineTo(coneHalfW, -coneLen);
                fovPath.close();
                canvas.drawPath(fovPath, fovPaint);
                canvas.restore();
            }

            // Red teardrop location pin
            canvas.drawCircle(cx, cy - f * 1.1f, f * 0.85f, pinPaint);
            pinPath.reset();
            pinPath.moveTo(cx - f * 0.66f, cy - f * 0.62f);
            pinPath.lineTo(cx + f * 0.66f, cy - f * 0.62f);
            pinPath.lineTo(cx, cy + f * 0.45f);
            pinPath.close();
            canvas.drawPath(pinPath, pinPaint);
            canvas.drawCircle(cx, cy - f * 1.1f, f * 0.32f, pinHolePaint);

            String lbl = s.mapAttr.contains("Google") ? "Google" : (s.mapAttr.contains("Esri") ? "Esri" : "OSM");
            float ls = boxSz * 0.18f;
            mapLogoFill.setTextSize(ls);
            mapLogoStroke.setTextSize(ls);
            mapLogoStroke.setStrokeWidth(Math.max(2f, ls * 0.22f));
            float ly = mapRect.bottom - boxSz * 0.09f;
            canvas.drawText(lbl, mapRect.centerX(), ly, mapLogoStroke);
            canvas.drawText(lbl, mapRect.centerX(), ly, mapLogoFill);
            canvas.restore();
        }

        // Right: 1:1 white rounded QR code box
        float cmpCenterX = vw - pad - boxSz / 2f;
        if (drawQr) {
            String url = String.format(Locale.US, "https://maps.google.com/?q=%.6f,%.6f", s.lat, s.lon);
            Bitmap qr = getQrBitmap(url);
            qrRect.set(vw - pad - boxSz, boxY, vw - pad, boxY + boxSz);
            canvas.drawRoundRect(qrRect, boxRad, boxRad, qrBgPaint);
            if (qr != null) {
                float qPad = boxSz * 0.08f;
                float qSize = boxSz - qPad * 2f;
                dstRect.set(qrRect.left + qPad, qrRect.top + qPad, qrRect.left + qPad + qSize, qrRect.top + qPad + qSize);
                canvas.drawBitmap(qr, null, dstRect, qrBmpPaint);
            }
            cmpCenterX = qrRect.centerX();
        }

        // Floating enhanced circular compass dial directly ABOVE QR code
        if (s.showBearing) {
            float cmpR = Math.max(f * 1.48f, boxSz * 0.25f);
            boolean hasPill = s.hasBearing && !"dial".equals(s.dirStyle);
            float cmpCy = barTop - cmpR - (hasPill ? cmpR * 0.56f : pad * 0.55f);
            drawCompassDial(canvas, cmpCenterX, cmpCy, cmpR, s.hasBearing ? s.bearing : 0.0, s);
        }
    }
}
