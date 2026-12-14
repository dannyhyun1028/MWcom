package com.hatch.mwkeymapper;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;

/**
 * 전체 화면 투명 오버레이.
 * - 플레이 모드: 마우스 이동/클릭/휠을 받아 서비스로 전달 (터치는 여기서 소비됨)
 * - 편집 모드: 키 라벨이 붙은 색상 점을 표시하고 드래그로 위치 조정.
 *   아래쪽에 큰 [▶ 시작하기] [함선/헬기] [끄기] 버튼 바가 있습니다.
 */
public class OverlayView extends View {

    public interface Listener {
        void onMouseMove(float dx, float dy);

        void onMouseButton(int button, boolean down);

        void onMouseWheel(float delta);

        void onEditDrag(float x, float y, boolean finished);

        void onEditStart();

        void onEditStop();

        void onEditToggleMode();
    }

    // 그룹 색상: 이동=파랑, 무기=주황/빨강, 기타=초록
    private static final int[] GROUP_COLORS = {
            Color.rgb(41, 121, 255),
            Color.rgb(255, 87, 34),
            Color.rgb(34, 197, 94),
    };
    private static final String[] GROUP_NAMES = {"이동", "무기", "기타"};

    private Listener listener;
    private boolean editMode;
    private String mode = Config.MODE_SHIP;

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
        setFocusable(false);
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

    public void setEditMode(boolean editMode, String mode) {
        this.editMode = editMode;
        this.mode = mode;
        lastHoverX = -1f;
        lastHoverY = -1f;
        invalidate();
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
                getWidth() * 0.46f, getHeight() - dp(10));
    }

    private RectF modeBtnRect() {
        float h = barHeight();
        return new RectF(getWidth() * 0.48f, getHeight() - h + dp(10),
                getWidth() * 0.74f, getHeight() - dp(10));
    }

    private RectF stopBtnRect() {
        float h = barHeight();
        return new RectF(getWidth() * 0.76f, getHeight() - h + dp(10),
                getWidth() - dp(16), getHeight() - dp(10));
    }

    private void drawButton(Canvas canvas, RectF r, int color, String text) {
        btnPaint.setColor(color);
        canvas.drawRoundRect(r, dp(14), dp(14), btnPaint);
        btnTextPaint.setTextSize(dp(20));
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
        String modeName = Config.MODE_HELI.equals(mode) ? "헬기" : "함선";
        canvas.drawText("위치 맞추기 (" + modeName + " 모드)", dp(20), bannerTop + dp(28), textPaint);
        textPaint.setFakeBoldText(false);
        textPaint.setTextSize(dp(16));
        canvas.drawText("점을 실제 버튼 위치로 드래그하세요. 다 되면 아래 ▶ 시작하기를 누르세요.",
                dp(20), bannerTop + dp(56), textPaint);

        // 범례 (오른쪽 위)
        textPaint.setTextSize(dp(15));
        float legendX = w - dp(20);
        for (int i = GROUP_NAMES.length - 1; i >= 0; i--) {
            String name = GROUP_NAMES[i];
            float tw = textPaint.measureText(name);
            legendX -= tw;
            canvas.drawText(name, legendX, bannerTop + dp(28), textPaint);
            dotPaint.setColor(GROUP_COLORS[i]);
            canvas.drawCircle(legendX - dp(13), bannerTop + dp(22), dp(8), dotPaint);
            legendX -= dp(42);
        }

        // 점 + 키 라벨
        float dotR = dp(14);
        ringPaint.setStrokeWidth(dp(2));
        textPaint.setTextSize(dp(15));
        textPaint.setFakeBoldText(true);
        for (Config.PointDef def : Config.pointsFor(mode)) {
            float[] p = Config.point(getContext(), mode, def.id);
            float x = p[0] * w;
            float y = p[1] * h;
            dotPaint.setColor(GROUP_COLORS[def.group]);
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
        float ax = 0.52f * w;
        float ay = 0.42f * h;
        ringPaint.setColor(Color.YELLOW);
        canvas.drawCircle(ax, ay, dp(11), ringPaint);
        textPaint.setTextSize(dp(14));
        canvas.drawText("마우스 조준", ax + dp(16), ay + dp(5), textPaint);
        ringPaint.setColor(Color.WHITE);

        // 하단 버튼 바
        barPaint.setColor(Color.argb(235, 16, 24, 32));
        canvas.drawRect(0, h - barHeight(), w, h, barPaint);
        drawButton(canvas, startBtnRect(), Color.rgb(22, 163, 74), "▶ 시작하기");
        drawButton(canvas, modeBtnRect(), Color.rgb(37, 99, 235),
                Config.MODE_HELI.equals(mode) ? "함선으로 바꾸기" : "헬기로 바꾸기");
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
                // 하단 버튼 바 터치/클릭 우선 처리
                if (listener != null) {
                    if (startBtnRect().contains(x, y)) {
                        listener.onEditStart();
                        return true;
                    }
                    if (modeBtnRect().contains(x, y)) {
                        listener.onEditToggleMode();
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
