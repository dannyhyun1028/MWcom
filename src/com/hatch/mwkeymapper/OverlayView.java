package com.hatch.mwkeymapper;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.inputmethod.InputMethodManager;
import android.widget.FrameLayout;

/**
 * 전체 화면 투명 오버레이.
 * - 플레이 모드: 마우스 이동/클릭/휠을 받아 서비스로 전달 (터치는 여기서 소비됨)
 * - v0.11: 영문 키 캡처는 오버레이 자체가 키 포커스를 가져
 *   dispatchKeyEvent로 원본 키코드를 직접 받는 방식입니다.
 *   v0.9/v0.10의 숨은 EditText 문자 폴백은 삼성 키보드 툴바/검색창을
 *   띄우고 숫자 키까지 막아 제거했습니다. IME 대상 뷰가 없으면
 *   하단 툴바가 뜨지 않습니다.
 * - 편집 모드: 함선 점과 헬기 점을 한 화면에 표시하고 드래그로 위치 조정.
 *   위쪽 칩(전체/함선/헬기)은 배치할 때 보기 편하라고 거르는 용도일 뿐,
 *   플레이 모드 선택이 아닙니다. 아래쪽에 큰 [▶ 시작하기] [끄기] 버튼 바가 있습니다.
 */
public class OverlayView extends FrameLayout {

    public interface Listener {
        void onMouseMove(float dx, float dy);

        void onMouseButton(int button, boolean down);

        void onMouseWheel(float delta);

        void onEditDrag(float x, float y, boolean finished);

        void onEditStart();

        void onEditStop();

        void onEditTestThrottle();

        /** 오버레이 창이 직접 받은 키 이벤트. 소비했으면 true. */
        boolean onOverlayKeyEvent(KeyEvent event);
    }

    // 편집 화면 점 필터 (플레이 모드 아님)
    public static final int FILTER_ALL = 0;
    public static final int FILTER_SHIP = 1;
    public static final int FILTER_HELI = 2;

    // 함선 점 색상: 이동=파랑, 무기=주황, 기타=초록
    private static final int[] SHIP_COLORS = {
            Color.rgb(41, 121, 255),
            Color.rgb(255, 87, 34),
            Color.rgb(34, 197, 94),
    };
    // 헬기 점 색상: 이동=보라, 무기=자홍, 기타=청록 (함선 점과 구분)
    private static final int[] HELI_COLORS = {
            Color.rgb(147, 51, 234),
            Color.rgb(219, 39, 119),
            Color.rgb(13, 148, 136),
    };

    private Listener listener;
    private boolean editMode;
    private int filter = FILTER_ALL;

    private float lastHoverX = -1f;
    private float lastHoverY = -1f;
    private boolean primaryDown;
    private boolean secondaryDown;

    private final Paint dotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ringPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint labelBgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bgPaint = new Paint();
    private final Paint barPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint btnPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint btnTextPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    public OverlayView(Context context) {
        super(context);
        // FrameLayout은 기본적으로 onDraw를 건너뛰므로 명시적으로 켭니다.
        setWillNotDraw(false);
        setFocusable(true);
        setFocusableInTouchMode(true);

        dotPaint.setStyle(Paint.Style.FILL);
        ringPaint.setColor(Color.WHITE);
        ringPaint.setStyle(Paint.Style.STROKE);
        textPaint.setColor(Color.WHITE);
        labelBgPaint.setColor(Color.argb(190, 0, 0, 0));
        labelBgPaint.setStyle(Paint.Style.FILL);
        bgPaint.setColor(Color.argb(80, 0, 0, 0));
        barPaint.setColor(Color.argb(225, 16, 24, 32));
        barPaint.setStyle(Paint.Style.FILL);
        btnPaint.setStyle(Paint.Style.FILL);
        btnTextPaint.setColor(Color.WHITE);
        btnTextPaint.setTextAlign(Paint.Align.CENTER);
        btnTextPaint.setFakeBoldText(true);
    }

    private float dp(float v) {
        return v * getResources().getDisplayMetrics().density;
    }

    public void setListener(Listener listener) {
        this.listener = listener;
    }

    /**
     * PLAY 중 오버레이 자체에 키 포커스를 줍니다. IME 대상 뷰가 없으므로
     * 삼성 키보드 툴바/검색창이 뜨지 않고, 하드웨어 키는 원본 키코드로
     * dispatchKeyEvent에 직접 전달될 것으로 기대합니다.
     */
    public void requestKeyFocus() {
        post(() -> {
            requestFocus();
            hideSoftInput();
        });
    }

    /** PLAY 종료/편집 전환 시 포커스 해제 + 소프트 키보드/툴바 확실히 내리기. */
    public void clearKeyFocus() {
        clearFocus();
        hideSoftInput();
    }

    private void hideSoftInput() {
        try {
            InputMethodManager imm = (InputMethodManager)
                    getContext().getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null && getWindowToken() != null) {
                imm.hideSoftInputFromWindow(getWindowToken(), 0);
            }
        } catch (Exception ignored) {
        }
    }

    @Override
    protected void onFocusChanged(boolean gainFocus, int direction,
                                  android.graphics.Rect previouslyFocusedRect) {
        super.onFocusChanged(gainFocus, direction, previouslyFocusedRect);
        // PLAY 중(편집 아님) 포커스를 잃으면 다시 요청해 키 캡처를 유지합니다.
        // 편집 전환 시에는 setEditMode(true)가 먼저 호출되므로 재요청하지 않습니다.
        if (!gainFocus && !editMode) {
            post(this::requestKeyFocus);
        }
    }

    @Override
    public void onWindowFocusChanged(boolean hasWindowFocus) {
        super.onWindowFocusChanged(hasWindowFocus);
        // 게임 전면 전환 등으로 창 포커스가 돌아오면 뷰 포커스도 다시 잡습니다.
        if (hasWindowFocus && !editMode && !hasFocus()) {
            requestKeyFocus();
        }
    }

    /**
     * 오버레이 창이 직접 받는 키 이벤트 경로.
     * 매핑 키는 서비스가 소비합니다. IME로 넘길 뷰가 없으므로
     * 미매핑 키도 여기서 끝납니다(게임 창으로 새지 않음).
     */
    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (listener != null && listener.onOverlayKeyEvent(event)) {
            return true;
        }
        return super.dispatchKeyEvent(event);
    }

    /**
     * 문자 -> 매핑 키코드. 매핑 대상이 아니면 KEYCODE_UNKNOWN.
     * v0.11: 문자 폴백은 제거했지만, dispatchKeyEvent로 온 KeyEvent의
     * unicodeChar가 한글 자모(ㅈ 등)로 오는 경우를 대비해 유지합니다.
     * 두벌식 자모와 쌍자모를 같은 영문 키로 매핑합니다.
     */
    public static int charToKeyCode(char c) {
        switch (Character.toLowerCase(c)) {
            case 'q': case 'ㅂ': case 'ㅃ': return KeyEvent.KEYCODE_Q;
            case 'w': case 'ㅈ': case 'ㅉ': return KeyEvent.KEYCODE_W;
            case 'e': case 'ㄷ': case 'ㄸ': return KeyEvent.KEYCODE_E;
            case 'r': case 'ㄱ': case 'ㄲ': return KeyEvent.KEYCODE_R;
            case 't': case 'ㅅ': case 'ㅆ': return KeyEvent.KEYCODE_T;
            case 'y': case 'ㅛ': return KeyEvent.KEYCODE_Y;
            case 'u': case 'ㅕ': return KeyEvent.KEYCODE_U;
            case 'i': case 'ㅑ': return KeyEvent.KEYCODE_I;
            case 'o': case 'ㅐ': case 'ㅒ': return KeyEvent.KEYCODE_O;
            case 'p': case 'ㅔ': case 'ㅖ': return KeyEvent.KEYCODE_P;
            case 'a': case 'ㅁ': return KeyEvent.KEYCODE_A;
            case 's': case 'ㄴ': return KeyEvent.KEYCODE_S;
            case 'd': case 'ㅇ': return KeyEvent.KEYCODE_D;
            case 'f': case 'ㄹ': return KeyEvent.KEYCODE_F;
            case 'g': case 'ㅎ': return KeyEvent.KEYCODE_G;
            case 'h': case 'ㅗ': return KeyEvent.KEYCODE_H;
            case 'j': case 'ㅓ': return KeyEvent.KEYCODE_J;
            case 'k': case 'ㅏ': return KeyEvent.KEYCODE_K;
            case 'l': case 'ㅣ': return KeyEvent.KEYCODE_L;
            case 'z': case 'ㅋ': return KeyEvent.KEYCODE_Z;
            case 'x': case 'ㅌ': return KeyEvent.KEYCODE_X;
            case 'c': case 'ㅊ': return KeyEvent.KEYCODE_C;
            case 'v': case 'ㅍ': return KeyEvent.KEYCODE_V;
            case 'b': case 'ㅠ': return KeyEvent.KEYCODE_B;
            case 'n': case 'ㅜ': return KeyEvent.KEYCODE_N;
            case 'm': case 'ㅡ': return KeyEvent.KEYCODE_M;
            case ' ': return KeyEvent.KEYCODE_SPACE;
            case '1': return KeyEvent.KEYCODE_1;
            case '2': return KeyEvent.KEYCODE_2;
            case '3': return KeyEvent.KEYCODE_3;
            case '4': return KeyEvent.KEYCODE_4;
            case '5': return KeyEvent.KEYCODE_5;
            case '6': return KeyEvent.KEYCODE_6;
            case '7': return KeyEvent.KEYCODE_7;
            default: return KeyEvent.KEYCODE_UNKNOWN;
        }
    }


    public void setEditMode(boolean editMode) {
        this.editMode = editMode;
        lastHoverX = -1f;
        lastHoverY = -1f;
        invalidate();
    }

    /** 지금 편집 화면에 보이는 점들 (필터 적용). */
    public java.util.List<Config.PointDef> visiblePoints() {
        java.util.List<Config.PointDef> out = new java.util.ArrayList<>();
        for (Config.PointDef def : Config.allPoints()) {
            if (filter == FILTER_SHIP && !Config.MODE_SHIP.equals(def.context)) continue;
            if (filter == FILTER_HELI && !Config.MODE_HELI.equals(def.context)) continue;
            out.add(def);
        }
        return out;
    }

    private int colorFor(Config.PointDef def) {
        return Config.MODE_HELI.equals(def.context)
                ? HELI_COLORS[def.group] : SHIP_COLORS[def.group];
    }

    public void refresh() {
        invalidate();
    }

    // ---------- 편집 모드 하단 버튼 바 ----------
    private float barHeight() {
        return dp(76);
    }

    private RectF startBtnRect() {
        float h = barHeight();
        return new RectF(dp(16), getHeight() - h + dp(10),
                getWidth() * 0.68f, getHeight() - dp(10));
    }

    // 편집 모드 W 테스트 버튼 (하단 바 위 왼쪽)
    private RectF testBtnRect() {
        return new RectF(dp(16), getHeight() - barHeight() - dp(58),
                dp(16) + dp(150), getHeight() - barHeight() - dp(10));
    }

    private RectF stopBtnRect() {
        float h = barHeight();
        return new RectF(getWidth() * 0.70f, getHeight() - h + dp(10),
                getWidth() - dp(16), getHeight() - dp(10));
    }

    // 필터 칩 (전체/함선/헬기) — 배너 아래 오른쪽
    private RectF chipRect(int index) {
        float chipW = dp(92);
        float chipH = dp(40);
        float top = dp(52) + dp(82);
        float right = getWidth() - dp(16) - (2 - index) * (chipW + dp(8));
        return new RectF(right - chipW, top, right, top + chipH);
    }

    private void drawButton(Canvas canvas, RectF r, int color, String text) {
        btnPaint.setColor(color);
        canvas.drawRoundRect(r, dp(14), dp(14), btnPaint);
        btnTextPaint.setTextSize(dp(20));
        while (btnTextPaint.measureText(text) > r.width() - dp(12)
                && btnTextPaint.getTextSize() > dp(11)) {
            btnTextPaint.setTextSize(btnTextPaint.getTextSize() - dp(1));
        }
        Paint.FontMetrics fm = btnTextPaint.getFontMetrics();
        float ty = r.centerY() - (fm.ascent + fm.descent) / 2f;
        canvas.drawText(text, r.centerX(), ty, btnTextPaint);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (!editMode) {
            return;
        }
        int w = getWidth();
        int h = getHeight();
        canvas.drawRect(0, 0, w, h, bgPaint);

        // 상단 안내 배너 (플로팅 MW 버튼 아래에 오도록 여백 확보)
        float bannerTop = dp(52);
        float bannerBottom = bannerTop + dp(74);
        barPaint.setColor(Color.argb(225, 16, 24, 32));
        canvas.drawRect(0, bannerTop, w, bannerBottom, barPaint);
        textPaint.setTextAlign(Paint.Align.LEFT);
        textPaint.setFakeBoldText(true);
        textPaint.setTextSize(dp(19));
        canvas.drawText("위치 맞추기 (함선+헬기 통합)", dp(20), bannerTop + dp(28), textPaint);
        textPaint.setFakeBoldText(false);
        textPaint.setTextSize(dp(16));
        canvas.drawText("🚢 함선 점과 🚁 헬기 점을 실제 버튼 위치로 드래그하세요. 다 되면 아래 ▶ 시작하기!",
                dp(20), bannerTop + dp(56), textPaint);

        // 범례 (오른쪽 위)
        textPaint.setTextSize(dp(15));
        String[] legend = {"🚢 함선 점", "🚁 헬기 점"};
        int[] legendColors = {SHIP_COLORS[1], HELI_COLORS[1]};
        float legendX = w - dp(20);
        for (int i = legend.length - 1; i >= 0; i--) {
            float tw = textPaint.measureText(legend[i]);
            legendX -= tw;
            canvas.drawText(legend[i], legendX, bannerTop + dp(28), textPaint);
            dotPaint.setColor(legendColors[i]);
            canvas.drawCircle(legendX - dp(13), bannerTop + dp(22), dp(8), dotPaint);
            legendX -= dp(42);
        }

        // 필터 칩: 배치할 때 점이 많으면 걸러 보기 (플레이 모드 선택 아님)
        String[] chipNames = {"전체 점", "🚢 함선만", "🚁 헬기만"};
        for (int i = 0; i < chipNames.length; i++) {
            boolean selected = filter == i;
            drawButton(canvas, chipRect(i),
                    selected ? Color.rgb(37, 99, 235) : Color.argb(200, 55, 65, 81),
                    chipNames[i]);
        }

        // 점 + 키 라벨
        float dotR = dp(14);
        ringPaint.setStrokeWidth(dp(2));
        textPaint.setTextSize(dp(15));
        textPaint.setFakeBoldText(true);
        for (Config.PointDef def : visiblePoints()) {
            float[] p = Config.point(getContext(), def.context, def.id);
            float x = p[0] * w;
            float y = p[1] * h;
            dotPaint.setColor(colorFor(def));
            canvas.drawCircle(x, y, dotR, dotPaint);
            canvas.drawCircle(x, y, dotR, ringPaint);

            String label = def.label();
            float tw = textPaint.measureText(label);
            float padX = dp(7);
            float labelW = tw + padX * 2;
            float labelH = dp(26);
            // 오른쪽 끝이면 라벨을 점 왼쪽에 표시 (잘림 방지)
            float labelX = x + dotR + dp(5);
            if (labelX + labelW > w - dp(6)) {
                labelX = x - dotR - dp(5) - labelW;
            }
            if (labelX < dp(6)) {
                labelX = dp(6);
            }
            float labelY = y - labelH / 2f;
            if (labelY < bannerBottom + dp(4)) {
                labelY = bannerBottom + dp(4);
            }
            if (labelY + labelH > h - barHeight() - dp(4)) {
                labelY = h - barHeight() - dp(4) - labelH;
            }
            RectF bg = new RectF(labelX, labelY, labelX + labelW, labelY + labelH);
            canvas.drawRoundRect(bg, dp(8), dp(8), labelBgPaint);
            Paint.FontMetrics fm = textPaint.getFontMetrics();
            float ty = bg.centerY() - (fm.ascent + fm.descent) / 2f;
            canvas.drawText(label, labelX + padX, ty, textPaint);
        }
        textPaint.setFakeBoldText(false);

        // 조준 스와이프 시작점 표시
        float ax = 0.50f * w;
        float ay = 0.50f * h;
        ringPaint.setColor(Color.YELLOW);
        canvas.drawCircle(ax, ay, dp(11), ringPaint);
        textPaint.setTextSize(dp(14));
        canvas.drawText("마우스 조준", ax + dp(16), ay + dp(5), textPaint);
        ringPaint.setColor(Color.WHITE);

        // W 테스트 버튼: 누르면 W 스로틀 탭을 실제로 실행해 눈으로 확인
        drawButton(canvas, testBtnRect(), Color.rgb(217, 119, 6), "🧪 W 테스트");

        // 하단 버튼 바
        barPaint.setColor(Color.argb(235, 16, 24, 32));
        canvas.drawRect(0, h - barHeight(), w, h, barPaint);
        drawButton(canvas, startBtnRect(), Color.rgb(22, 163, 74), "▶ 시작하기 (함선부터)");
        drawButton(canvas, stopBtnRect(), Color.rgb(75, 85, 99), "끄기");
    }

    private boolean isMouse(MotionEvent event) {
        return (event.getSource() & InputDevice.SOURCE_MOUSE) == InputDevice.SOURCE_MOUSE
                || event.getToolType(0) == MotionEvent.TOOL_TYPE_MOUSE;
    }

    @Override
    public boolean onHoverEvent(MotionEvent event) {
        if (isMouse(event) && event.getActionMasked() == MotionEvent.ACTION_HOVER_MOVE) {
            handleHover(event.getX(), event.getY());
            return true;
        }
        return super.onHoverEvent(event);
    }

    @Override
    public boolean onGenericMotionEvent(MotionEvent event) {
        if (!isMouse(event)) {
            return super.onGenericMotionEvent(event);
        }
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_HOVER_MOVE) {
            handleHover(event.getX(), event.getY());
            return true;
        }
        if (action == MotionEvent.ACTION_SCROLL) {
            float v = event.getAxisValue(MotionEvent.AXIS_VSCROLL);
            if (v != 0f && listener != null && !editMode) {
                listener.onMouseWheel(v);
            }
            return true;
        }
        return super.onGenericMotionEvent(event);
    }

    private void handleHover(float x, float y) {
        if (editMode || listener == null) {
            lastHoverX = x;
            lastHoverY = y;
            return;
        }
        if (lastHoverX >= 0f) {
            float dx = x - lastHoverX;
            float dy = y - lastHoverY;
            // 화면 반대편으로 순간이동한 값은 버림
            if (Math.abs(dx) < 300f && Math.abs(dy) < 300f && (dx != 0f || dy != 0f)) {
                listener.onMouseMove(dx, dy);
            }
        }
        lastHoverX = x;
        lastHoverY = y;
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        int action = event.getActionMasked();
        if (editMode) {
            float x = event.getX();
            float y = event.getY();
            if (action == MotionEvent.ACTION_DOWN) {
                // 필터 칩 터치 우선 처리
                for (int i = 0; i < 3; i++) {
                    if (chipRect(i).contains(x, y)) {
                        filter = i;
                        invalidate();
                        return true;
                    }
                }
                // W 테스트 버튼 우선 처리
                if (listener != null && testBtnRect().contains(x, y)) {
                    listener.onEditTestThrottle();
                    return true;
                }
                // 하단 버튼 바 터치/클릭 우선 처리
                if (listener != null) {
                    if (startBtnRect().contains(x, y)) {
                        listener.onEditStart();
                        return true;
                    }
                    if (stopBtnRect().contains(x, y)) {
                        listener.onEditStop();
                        return true;
                    }
                }
                if (y > getHeight() - barHeight()) {
                    return true; // 버튼 바 영역에서는 드래그 시작 안 함
                }
                if (listener != null) {
                    listener.onEditDrag(x, y, false);
                }
                return true;
            }
            if (action == MotionEvent.ACTION_MOVE) {
                if (listener != null) {
                    listener.onEditDrag(x, y, false);
                }
                return true;
            }
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                if (listener != null) {
                    listener.onEditDrag(x, y, true);
                }
                return true;
            }
            return true;
        }

        if (isMouse(event)) {
            int buttons = event.getButtonState();
            boolean primary = (buttons & MotionEvent.BUTTON_PRIMARY) != 0;
            boolean secondary = (buttons & MotionEvent.BUTTON_SECONDARY) != 0;
            if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_MOVE) {
                // 버튼을 누른 채 움직이면 조준도 같이 전달
                if (action == MotionEvent.ACTION_MOVE) {
                    handleHover(event.getX(), event.getY());
                } else {
                    lastHoverX = event.getX();
                    lastHoverY = event.getY();
                }
                if (primary != primaryDown) {
                    primaryDown = primary;
                    if (listener != null) {
                        listener.onMouseButton(MotionEvent.BUTTON_PRIMARY, primary);
                    }
                }
                if (secondary != secondaryDown) {
                    secondaryDown = secondary;
                    if (listener != null) {
                        listener.onMouseButton(MotionEvent.BUTTON_SECONDARY, secondary);
                    }
                }
                return true;
            }
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                if (primaryDown && listener != null) {
                    listener.onMouseButton(MotionEvent.BUTTON_PRIMARY, false);
                }
                if (secondaryDown && listener != null) {
                    listener.onMouseButton(MotionEvent.BUTTON_SECONDARY, false);
                }
                primaryDown = false;
                secondaryDown = false;
                lastHoverX = event.getX();
                lastHoverY = event.getY();
                return true;
            }
            return true;
        }
        // 플레이 모드에서는 터치스크린 입력이 게임으로 전달되지 않습니다 (문서화된 제한).
        return true;
    }
}
