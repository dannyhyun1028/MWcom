package com.hatch.mwkeymapper;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.view.InputDevice;
import android.accessibilityservice.GestureDescription;
import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Point;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 키보드/마우스 입력을 터치 제스처로 바꿔주는 접근성 서비스.
 * 매크로/자동사격/에임봇 없음: 실제 사용자 입력만 변환합니다.
 */
public class MapperService extends AccessibilityService implements OverlayView.Listener {

    public enum State {OFF, PLAY, EDIT}

    public static MapperService instance;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private WindowManager windowManager;
    private OverlayView overlay;
    private View keyWindow;
    private boolean keyWindowFocusable = true;
    private TextView floatingButton;
    private State state = State.OFF;

    private final Set<Integer> heldKeys = new HashSet<>();
    private final Map<Integer, Long> heldKeySeenAt = new HashMap<>();
    private boolean mouseFireHeld;
    private boolean spaceFireHeld;

    // v0.37: 일반 A/D는 누르고 있는 동안 조타하고, Ctrl+A/D는 한 번
    // 누르면 계속 조타되는 고정 상태로 전환합니다. 같은 조합을 다시
    // 누르면 해제되고, 반대 조합은 방향을 바꾸며, 일반 A/D를 누르면
    // 고정이 풀리고 수동 조타로 돌아갑니다.
    private boolean ctrlHeld;
    private long ctrlSeenAt;
    private int manualRudderDirection;
    private int latchedRudderDirection;
    private int rudderDirection; // 실제 적용 중인 방향: -1 좌타, 0 없음, 1 우타
    private boolean plainRudderLeftHeld;
    private boolean plainRudderRightHeld;
    private long plainRudderLeftSeenAt;
    private long plainRudderRightSeenAt;
    private boolean manualRudderSuppressed;
    private long lastCtrlChordToggleAt;
    private int lastCtrlChordDirection;
    private int lastRudderKeyPressed;
    private final Runnable manualRudderStopRunnable = () -> {
        long now = System.currentTimeMillis();
        if (plainRudderLeftHeld && now - plainRudderLeftSeenAt > 300) {
            plainRudderLeftHeld = false;
        }
        if (plainRudderRightHeld && now - plainRudderRightSeenAt > 300) {
            plainRudderRightHeld = false;
        }
        if (!plainRudderLeftHeld && !plainRudderRightHeld) {
            manualRudderSuppressed = false;
        }
        recomputeManualRudderDirection();
    };

    // v0.12 키 캡처 2경로: 접근성 onKeyEvent + 전용 키 캡처 창 dispatchKeyEvent.
    // v0.11은 전체화면 오버레이 자체가 포커스를 가져 영문/숫자 키 표시는 됐지만
    // 주입 제스처가 게임에 적용되지 않았습니다(숫자까지 회귀). 그래서 전체화면
    // 오버레이는 포커스 불가로 되돌리고(v0.8까지 무장이 동작하던 경로), 키 캡처는
    // 터치 투과인 2px 전용 창이 따로 맡습니다. IME 대상 뷰가 없어 툴바도 없습니다.
    // 같은 키가 두 경로로 중복 도착하면 60ms 안에서는 1회만 실행합니다.
    // (길게 누름 반복은 repeatCount>0 경로로 따로 처리돼 막히지 않습니다.)
    private final Map<Integer, Long> lastAcceptedDownAt = new HashMap<>();
    private long lastToggleAt;

    // 제스처 큐 (v0.6 우선순위 구조):
    // 키 제스처(이동/무기 등) > 마우스 조준 > 사격 반복 순으로 실행해
    // 조준 스와이프가 이동/무기 입력을 밀어내 버리지 않게 합니다.
    // 조준은 큐에 쌓지 않고 누적 델타만 유지하다가 실행 시점에 최신값으로
    // 한 번만 스와이프합니다(코얼레싱). 사격 반복도 최신 1개만 유지합니다.
    private static final class QueuedGesture {
        final GestureDescription gesture;
        final String tag; // 같은 태그 중복 방지 (이동/사격 반복)
        final boolean dropKeyFocus; // 키 제스처: 주입 동안 키 캡처 창 포커스를 내림
        final java.util.List<String> tags = new java.util.ArrayList<>();

        QueuedGesture(GestureDescription gesture, String tag) {
            this(gesture, tag, false);
        }

        QueuedGesture(GestureDescription gesture, String tag, boolean dropKeyFocus) {
            this.gesture = gesture;
            this.tag = tag;
            this.dropKeyFocus = dropKeyFocus;
            if (tag != null) {
                tags.add(tag);
            }
        }
    }

    private final ArrayDeque<QueuedGesture> keyQueue = new ArrayDeque<>();
    private QueuedGesture pendingFire; // 사격 반복 (최신 1개만)
    private boolean aimReady;          // 누적된 조준 델타 실행 대기 중
    private final Set<String> runningTags = new HashSet<>(); // 실행 중 태그들
    private boolean dispatching;
    private int gestureGeneration;     // 워치독/콜백 세대 구분 (늦은 콜백 무시)
    private boolean lastWasKeyGesture; // 키/조준 번갈아 실행해 시점 끊김 방지
    private long lastGestureFinishAt;
    private boolean pumpScheduled;

    // 제스처 주입 동안 오버레이/버튼이 주입 터치를 가로채지 않도록
    // 일시적으로 FLAG_NOT_TOUCHABLE로 바꿉니다. (v0.5 핵심 수정)
    private boolean touchPassThrough;

    // 입력 진단: PLAY 중 마지막으로 받은 입력을 MW 버튼 라벨에 잠깐 표시
    private String lastInputLabel;
    private String lastInputBase; // 제스처 결과(✓/취소/실패)를 붙일 원본 라벨
    private final Runnable restoreKeyFocusRunnable = () -> {
        if (state == State.PLAY) {
            setKeyWindowFocusable(true);
        }
    };
    private String lastFloatingText;
    private int lastFloatingBackground;
    private final Runnable clearInputLabelRunnable = () -> {
        lastInputLabel = null;
        lastInputBase = null;
        updateFloatingLabel();
    };

    // 마우스 조준 누적값 (합쳐서 일정 간격으로 스와이프)
    private float aimDx;
    private float aimDy;
    private boolean aimFlushScheduled;

    private Config.PointDef dragPoint;

    // v0.22: Android 14+ AccessibilityService.onMotionEvent로 마우스를
    // 직접 캡처합니다. 오버레이를 거치지 않아 제스처 주입 중에도
    // 마우스 이동이 끊기지 않습니다.
    private boolean motionCapture;
    private float lastMotionX = -1f;
    private float lastMotionY = -1f;
    private boolean motionPrimaryDown;
    private boolean motionSecondaryDown;
    private boolean pointerCaptured;

    // v0.23 연속 드래그 조준 (마우스 직접 캡처로 캡처 끊김 문제 해소)
    private GestureDescription.StrokeDescription aimStroke;
    private float aimFingerX;
    private float aimFingerY;
    private final Runnable aimIdleEndRunnable = () -> {
        if (aimStroke != null && !dispatching
                && Math.hypot(aimDx, aimDy) < 1.5) {
            endAimStroke();
            pumpQueue();
        }
    };

    // 통합 조종 상태: 기본은 함선, E로 헬기 출격/복귀. F2는 상태가 어긋났을 때 수동 보정.
    private String controlState = Config.MODE_SHIP;

    private final Runnable repeatRunnable = new Runnable() {
        @Override
        public void run() {
            if (state != State.PLAY) {
                return;
            }
            // 포커스를 잠깐 내리는 동안 키 UP을 놓쳐도 이동이 영원히
            // 이어지지 않게, 3000ms 넘게 신호가 없는 누른 키는 해제합니다.
            // Ctrl+A/D 고정 조타는 이 감시 대상이 아닙니다. 일반 A/D는
            // UP을 놓친 경우에만 2초 뒤 풀립니다.
            long nowMs = System.currentTimeMillis();
            heldKeys.removeIf(code -> {
                Long seen = heldKeySeenAt.get(code);
                return seen == null || nowMs - seen > 3000;
            });
            if (latchedRudderDirection == 0 && manualRudderDirection != 0) {
                long seenAt = manualRudderDirection < 0
                        ? plainRudderLeftSeenAt : plainRudderRightSeenAt;
                if (nowMs - seenAt > 2000) {
                    plainRudderLeftHeld = false;
                    plainRudderRightHeld = false;
                    manualRudderDirection = 0;
                    updateRudderDirection();
                }
            }
            try {
                performHeldActions();
            } catch (Exception ignored) {
                // 한 번의 오류로 반복 루프가 죽지 않게 합니다.
            }
            handler.postDelayed(this, 33);
        }
    };

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        instance = this;
        windowManager = (WindowManager) getSystemService(WINDOW_SERVICE);
        Config.migrateShipMovementPoints(this);
        // v0.7: WASD 점 4개를 HUD 기준 좌표로 강제 재배치 + 감도 기본값 상향 (각 1회)
        if (Config.forceShipMovementPointsV07(this)) {
            Toast.makeText(this, "WASD 점 위치를 실제 HUD 위치로 다시 맞췄어요. "
                    + "W/S는 셰브론을 클릭합니다.", Toast.LENGTH_LONG).show();
        }
        Config.migrateSensitivityV07(this);
        Config.migrateSensitivityV08(this);
        Config.migrateSensitivityV21(this);
        // F3을 몰라도 시작할 수 있게 MW 버튼을 항상 띄워둡니다.
        ensureFloatingButton();
        updateFloatingLabel();
        Toast.makeText(this, "MW 키매퍼 준비됨. 화면 위 MW 시작 버튼을 누르면 시작합니다.", Toast.LENGTH_SHORT).show();
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        // 화면 내용을 읽지 않습니다.
    }

    @Override
    public void onInterrupt() {
    }

    @Override
    public void onDestroy() {
        setStateInternal(State.OFF, true);
        removeKeyWindow();
        removeFloatingButton();
        if (instance == this) {
            instance = null;
        }
        super.onDestroy();
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        if (overlay != null && windowManager != null) {
            try {
                windowManager.updateViewLayout(overlay, overlayParams());
            } catch (Exception ignored) {
            }
            overlay.refresh();
        }
        if (state == State.PLAY) {
            ensureKeyWindow();
            requestKeyWindowFocus();
        }
    }

    public State getState() {
        return state;
    }

    private void clearAllHeld() {
        heldKeys.clear();
        heldKeySeenAt.clear();
        mouseFireHeld = false;
        spaceFireHeld = false;
        ctrlHeld = false;
        ctrlSeenAt = 0;
        manualRudderDirection = 0;
        latchedRudderDirection = 0;
        rudderDirection = 0;
        plainRudderLeftHeld = false;
        plainRudderRightHeld = false;
        plainRudderLeftSeenAt = 0;
        plainRudderRightSeenAt = 0;
        manualRudderSuppressed = false;
        lastCtrlChordToggleAt = 0;
        lastCtrlChordDirection = 0;
        lastRudderKeyPressed = 0;
        handler.removeCallbacks(manualRudderStopRunnable);
        removeQueuedRudder();
    }

    private void removeQueuedRudder() {
        keyQueue.removeIf(q -> q.tags.contains("rudderLeft")
                || q.tags.contains("rudderRight"));
    }

    /** 수동/고정 조타 중 실제로 적용할 방향을 확정합니다. */
    private void updateRudderDirection() {
        int next = latchedRudderDirection != 0
                ? latchedRudderDirection : manualRudderDirection;
        if (next == rudderDirection) {
            return;
        }
        rudderDirection = next;
        removeQueuedRudder();
        if (state == State.PLAY && !Config.MODE_HELI.equals(currentMode())
                && next != 0) {
            tapPointLong(next < 0 ? "rudderLeft" : "rudderRight");
        }
    }

    private void recomputeManualRudderDirection() {
        if (manualRudderSuppressed) {
            manualRudderDirection = 0;
        } else if (plainRudderLeftHeld && plainRudderRightHeld) {
            manualRudderDirection =
                    lastRudderKeyPressed == KeyEvent.KEYCODE_D ? 1 : -1;
        } else if (plainRudderLeftHeld) {
            manualRudderDirection = -1;
        } else if (plainRudderRightHeld) {
            manualRudderDirection = 1;
        } else {
            manualRudderDirection = 0;
        }
        updateRudderDirection();
    }

    /**
     * Ctrl+A/D 고정 조타를 켜거나 끕니다. 접근성/오버레이 두 경로로
     * 같은 조합이 중복 도착해도 두 번 토글되지 않게 짧게 막습니다.
     */
    private void toggleLatchedRudder(int direction) {
        long now = System.currentTimeMillis();
        if (direction == lastCtrlChordDirection
                && now - lastCtrlChordToggleAt < 250) {
            return;
        }
        lastCtrlChordToggleAt = now;
        lastCtrlChordDirection = direction;
        latchedRudderDirection = latchedRudderDirection == direction ? 0 : direction;
        manualRudderDirection = 0;
        manualRudderSuppressed = true;
        updateRudderDirection();
        if (latchedRudderDirection != 0 && state == State.PLAY
                && !Config.MODE_HELI.equals(currentMode())) {
            // 수동 조타와 방향이 같아 updateRudderDirection이 새 탭을
            // 만들지 않은 경우에도 이어질 탭이 있는지 보장합니다.
            tapPointLong(latchedRudderDirection < 0 ? "rudderLeft" : "rudderRight");
        }
    }

    /**
     * Space 조타 취소. 고정 조타뿐 아니라 수동 조타가 걸린 상태도
     * 즉시 풀고, 대기 중인 조타 탭을 버립니다. A/D를 계속 누르고
     * 있어도 다시 누르기 전에는 수동 조타가 재개되지 않습니다.
     */
    private boolean cancelRudder() {
        if (rudderDirection == 0) {
            return false;
        }
        latchedRudderDirection = 0;
        manualRudderDirection = 0;
        manualRudderSuppressed = true;
        spaceFireHeld = false;
        handler.removeCallbacks(manualRudderStopRunnable);
        updateRudderDirection();
        removeQueuedRudder();
        return true;
    }

    private void startPlainRudder(int code) {
        int direction = code == KeyEvent.KEYCODE_A ? -1 : 1;
        latchedRudderDirection = 0;
        manualRudderSuppressed = false;
        long now = System.currentTimeMillis();
        if (code == KeyEvent.KEYCODE_A) {
            plainRudderLeftHeld = true;
            plainRudderLeftSeenAt = now;
        } else {
            plainRudderRightHeld = true;
            plainRudderRightSeenAt = now;
        }
        handler.removeCallbacks(manualRudderStopRunnable);
        recomputeManualRudderDirection();
        if (state == State.PLAY && !Config.MODE_HELI.equals(currentMode())
                && rudderDirection == direction) {
            tapPointLong(direction < 0 ? "rudderLeft" : "rudderRight");
        }
    }

    /** 지금 조종 중인 기체 (Config.MODE_SHIP 또는 MODE_HELI). */
    public String currentMode() {
        return controlState;
    }

    private void setControlState(String next, String toast) {
        controlState = next;
        clearAllHeld();
        updateFloatingLabel();
        if (toast != null) {
            Toast.makeText(this, toast, Toast.LENGTH_SHORT).show();
        }
    }

    /** F2: 게임 화면과 앱 상태가 어긋났을 때(헬기 격추 등) 탭 없이 상태만 보정. */
    public void toggleControlState() {
        if (Config.MODE_HELI.equals(controlState)) {
            setControlState(Config.MODE_SHIP, "🚢 함선 조종으로 보정 (F2)");
        } else {
            setControlState(Config.MODE_HELI, "🚁 헬기 조종으로 보정 (F2)");
        }
    }

    public void setState(State newState) {
        setStateInternal(newState, false);
    }

    private void setStateInternal(State newState, boolean silent) {
        if (state == newState) {
            if (newState == State.OFF) {
                removeOverlay();
            }
            updateFloatingLabel();
            return;
        }
        state = newState;
        clearAllHeld();
        keyQueue.clear();
        pendingFire = null;
        aimReady = false;
        aimDx = 0;
        aimDy = 0;
        aimStroke = null;
        handler.removeCallbacks(aimIdleEndRunnable);
        handler.removeCallbacks(restoreKeyFocusRunnable);
        lastInputLabel = null;
        handler.removeCallbacks(clearInputLabelRunnable);
        handler.removeCallbacks(repeatRunnable);

        if (newState == State.OFF) {
            setMotionCapture(false);
            removeOverlay();
            removeKeyWindow();
            ensureFloatingButton();
            updateFloatingLabel();
            if (!silent) {
                Toast.makeText(this, "종료됨 — MW 시작 버튼으로 다시 켜기", Toast.LENGTH_SHORT).show();
            }
            return;
        }
        ensureOverlay();
        overlay.setEditMode(newState == State.EDIT);
        try {
            windowManager.updateViewLayout(overlay, overlayParams());
        } catch (Exception ignored) {
        }
        if (newState == State.PLAY) {
            setMotionCapture(true);
            controlState = Config.MODE_SHIP; // 플레이는 항상 함선 조종부터
            // MW 버튼이 오버레이 맨 위에 오도록 다시 올리고,
            // MW 키매퍼 팝업 창이 게임 위에 남지 않게 게임을 전면으로 가져옵니다.
            removeFloatingButton();
            ensureFloatingButton();
            bringGameToFront();
            // 키 캡처 전용 창(터치 투과)이 키 포커스를 갖도록 하고,
            // 게임 전면 전환 뒤에도 포커스가 유지되게 재요청합니다.
            keyWindowFocusable = true;
            ensureKeyWindow();
            requestKeyWindowFocus();
            for (long delay : new long[]{300, 900}) {
                handler.postDelayed(() -> {
                    if (state == State.PLAY) {
                        ensureKeyWindow();
                        requestKeyWindowFocus();
                    }
                }, delay);
            }
        } else {
            // 편집 중에는 마우스/키 캡처를 내려 평소대로 조작하게 합니다.
            setMotionCapture(false);
            removeKeyWindow();
        }
        updateFloatingLabel();
        if (newState == State.PLAY) {
            handler.postDelayed(repeatRunnable, 50);
            Toast.makeText(this, "🚢 함선 조종 시작 — E 헬기 출격/복귀, F3 또는 MW 버튼으로 끄기",
                    Toast.LENGTH_SHORT).show();
        } else {
            Toast.makeText(this, "편집 모드 — 점을 맞춘 뒤 아래 ▶ 시작하기를 누르세요",
                    Toast.LENGTH_SHORT).show();
        }
    }

    private String modeLabel() {
        return Config.MODE_HELI.equals(currentMode()) ? "🚁 헬기" : "🚢 함선";
    }

    /** 게임을 전면으로 가져옵니다. (MW 키매퍼 팝업 창이 게임 위에 남는 문제 방지) */
    private void bringGameToFront() {
        try {
            Intent launch = getPackageManager()
                    .getLaunchIntentForPackage("com.Shooter.ModernWarships");
            if (launch != null) {
                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                        | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
                        | Intent.FLAG_ACTIVITY_SINGLE_TOP);
                startActivity(launch);
            }
        } catch (Exception ignored) {
        }
    }

    private WindowManager.LayoutParams overlayParams() {
        // v0.12: 전체화면 오버레이는 항상 포커스 불가입니다. v0.11에서 이 창이
        // 포커스를 가지자 키 표시는 됐지만 주입 제스처가 게임에 적용되지
        // 않았습니다. 키 캡처는 터치 투과 전용 창(keyWindow)이 맡습니다.
        int flags = WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                | WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
        if (touchPassThrough || (motionCapture && state == State.PLAY)) {
            flags |= WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
        }
        WindowManager.LayoutParams p = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                flags,
                PixelFormat.TRANSLUCENT);
        p.gravity = Gravity.TOP | Gravity.START;
        // 소프트 키보드/툴바가 게임 화면에 뜨지 않게
        p.softInputMode = WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN
                | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING;
        return p;
    }

    private WindowManager.LayoutParams floatingButtonParams() {
        // v0.28: 종료 버튼은 제스처 중에도 항상 눌리게 투과시키지 않습니다.
        int flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN;
        WindowManager.LayoutParams p = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                flags,
                PixelFormat.TRANSLUCENT);
        p.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        p.y = 8;
        return p;
    }

    /**
     * 키 캡처 전용 창: 화면 구석 2x2px, 항상 터치 투과(NOT_TOUCHABLE)라
     * 주입 제스처와 마우스 입력을 막지 않으면서 키 포커스만 가집니다.
     * IME 대상 뷰가 없어 삼성 키보드 툴바/검색창이 뜨지 않습니다.
     */
    private WindowManager.LayoutParams keyWindowParams() {
        int flags = WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS;
        if (!keyWindowFocusable) {
            flags |= WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
        }
        WindowManager.LayoutParams p = new WindowManager.LayoutParams(
                2, 2,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                flags,
                PixelFormat.TRANSLUCENT);
        p.gravity = Gravity.TOP | Gravity.START;
        p.x = 0;
        p.y = 0;
        p.softInputMode = WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN
                | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING;
        return p;
    }

    private class KeyCaptureView extends View {
        KeyCaptureView() {
            super(MapperService.this);
            setFocusable(true);
            setFocusableInTouchMode(true);
        }

        @Override
        public boolean dispatchKeyEvent(KeyEvent event) {
            if (handleKeyEventInternal(event, "오버레이")) {
                return true;
            }
            return super.dispatchKeyEvent(event);
        }

        @Override
        public void onWindowFocusChanged(boolean hasWindowFocus) {
            super.onWindowFocusChanged(hasWindowFocus);
            if (hasWindowFocus && state == State.PLAY) {
                if (!hasFocus()) {
                    requestFocus();
                }
                // v0.24: 포인터 캡처로 커서를 가운데 고정하고 상대 이동만 받습니다.
                // 커서가 화면 끝에 닿아 움직임이 끊기는 문제를 없앱니다.
                if (motionCapture && !hasPointerCapture()) {
                    requestPointerCapture();
                }
            }
        }

        @Override
        public void onPointerCaptureChange(boolean hasCapture) {
            super.onPointerCaptureChange(hasCapture);
            pointerCaptured = hasCapture;
            lastMotionX = -1f;
            lastMotionY = -1f;
        }

        @Override
        public boolean onCapturedPointerEvent(MotionEvent event) {
            if (state != State.PLAY) {
                return false;
            }
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_MOVE) {
                float dx = event.getAxisValue(MotionEvent.AXIS_RELATIVE_X);
                float dy = event.getAxisValue(MotionEvent.AXIS_RELATIVE_Y);
                if ((dx != 0f || dy != 0f)
                        && Math.abs(dx) < 800f && Math.abs(dy) < 800f) {
                    onMouseMove(dx, dy);
                }
                return true;
            }
            if (action == MotionEvent.ACTION_SCROLL) {
                float v = event.getAxisValue(MotionEvent.AXIS_VSCROLL);
                if (v != 0f) {
                    onMouseWheel(v);
                }
                return true;
            }
            if (action == MotionEvent.ACTION_BUTTON_PRESS
                    || action == MotionEvent.ACTION_BUTTON_RELEASE) {
                boolean down = action == MotionEvent.ACTION_BUTTON_PRESS;
                int button = event.getActionButton();
                if (button == MotionEvent.BUTTON_PRIMARY
                        && down != motionPrimaryDown) {
                    motionPrimaryDown = down;
                    onMouseButton(MotionEvent.BUTTON_PRIMARY, down);
                } else if (button == MotionEvent.BUTTON_SECONDARY
                        && down != motionSecondaryDown) {
                    motionSecondaryDown = down;
                    onMouseButton(MotionEvent.BUTTON_SECONDARY, down);
                }
                return true;
            }
            return super.onCapturedPointerEvent(event);
        }
    }

    private void ensureKeyWindow() {
        if (windowManager == null) {
            windowManager = (WindowManager) getSystemService(WINDOW_SERVICE);
        }
        if (keyWindow != null || windowManager == null) {
            return;
        }
        keyWindow = new KeyCaptureView();
        try {
            windowManager.addView(keyWindow, keyWindowParams());
        } catch (Exception ignored) {
            keyWindow = null;
        }
    }

    private void requestKeyWindowFocus() {
        if (keyWindow == null) {
            return;
        }
        keyWindow.post(() -> {
            if (keyWindow != null && state == State.PLAY && keyWindowFocusable) {
                keyWindow.requestFocus();
                try {
                    android.view.inputmethod.InputMethodManager imm =
                            (android.view.inputmethod.InputMethodManager)
                                    getSystemService(INPUT_METHOD_SERVICE);
                    if (imm != null && keyWindow.getWindowToken() != null) {
                        imm.hideSoftInputFromWindow(keyWindow.getWindowToken(), 0);
                    }
                } catch (Exception ignored) {
                }
            }
        });
    }

    /**
     * v0.13: 키 제스처 주입 동안만 키 캡처 창 포커스를 내려 게임이
     * 포커스를 되찾게 합니다. 실기기 확인: 편집 모드(키 캡처 창 없음)
     * W 테스트는 속도가 올랐지만, PLAY에서 키 캡처 창이 포커스를 잡으면
     * 주입 탭이 게임에 적용되지 않았습니다.
     */
    private void setKeyWindowFocusable(boolean focusable) {
        if (keyWindowFocusable == focusable) {
            if (focusable) {
                requestKeyWindowFocus();
            }
            return;
        }
        keyWindowFocusable = focusable;
        if (keyWindow != null && windowManager != null) {
            try {
                windowManager.updateViewLayout(keyWindow, keyWindowParams());
            } catch (Exception ignored) {
            }
        }
        if (focusable) {
            requestKeyWindowFocus();
        }
    }

    private void removeKeyWindow() {
        if (keyWindow != null && windowManager != null) {
            try {
                windowManager.removeView(keyWindow);
            } catch (Exception ignored) {
            }
        }
        keyWindow = null;
        keyWindowFocusable = true;
    }

    /**
     * 제스처 주입 전후로 오버레이와 MW 버튼의 터치 가능 여부를 바꿉니다.
     * 주입 중에는 NOT_TOUCHABLE로 바꿔 주입 터치가 게임 창에 도달하게 하고,
     * 끝나면 반드시 원래대로 복원합니다.
     */
    private void setTouchPassThrough(boolean passThrough) {
        if (touchPassThrough == passThrough) {
            return;
        }
        touchPassThrough = passThrough;
        // PLAY + 마우스 직접 캡처에서는 오버레이가 이미 항상 투과이고
        // MW 버튼 레이아웃도 투과 여부와 무관합니다. 제스처마다 창
        // 레이아웃을 다시 적용하면 그 자체가 딜레이와 포커스 흔들림을
        // 만들므로, 이 상태에서는 레이아웃을 건드리지 않습니다.
        if (motionCapture && state == State.PLAY) {
            return;
        }
        if (windowManager == null) {
            return;
        }
        if (overlay != null) {
            try {
                windowManager.updateViewLayout(overlay, overlayParams());
            } catch (Exception ignored) {
            }
        }
    }

    private void ensureOverlay() {
        if (windowManager == null) {
            windowManager = (WindowManager) getSystemService(WINDOW_SERVICE);
        }
        if (overlay == null) {
            overlay = new OverlayView(this);
            overlay.setListener(this);
            windowManager.addView(overlay, overlayParams());
            // 오버레이가 나중에 추가되면 MW 버튼을 가리므로, 버튼을 다시 올려 맨 위에 둡니다.
            removeFloatingButton();
            ensureFloatingButton();
        }
        updateFloatingLabel();
    }

    /** 접근성 서비스가 켜져 있는 동안 항상 보이는 MW 시작/끄기 버튼. */
    private void ensureFloatingButton() {
        if (windowManager == null) {
            windowManager = (WindowManager) getSystemService(WINDOW_SERVICE);
        }
        if (floatingButton != null || windowManager == null) {
            return;
        }
        floatingButton = new TextView(this);
        floatingButton.setTextColor(0xFFFFFFFF);
        floatingButton.setPadding(44, 22, 44, 22);
        floatingButton.setTextSize(15f);
        floatingButton.setTypeface(null, android.graphics.Typeface.BOLD);
        floatingButton.setOnClickListener(v -> {
            // 탭: 꺼짐/편집 -> 플레이 시작, 플레이 중 -> 끄기
            if (state == State.PLAY) {
                setState(State.OFF);
            } else {
                setState(State.PLAY);
            }
        });
        floatingButton.setOnLongClickListener(v -> {
            // 길게 누르기: 위치 맞추기(편집) 모드
            setState(State.EDIT);
            return true;
        });
        try {
            windowManager.addView(floatingButton, floatingButtonParams());
        } catch (Exception ignored) {
            floatingButton = null;
        }
    }

    private void removeFloatingButton() {
        if (floatingButton != null && windowManager != null) {
            try {
                windowManager.removeView(floatingButton);
            } catch (Exception ignored) {
            }
        }
        floatingButton = null;
        lastFloatingText = null;
        lastFloatingBackground = 0;
    }

    private void updateFloatingLabel() {
        if (floatingButton == null) {
            return;
        }
        String text;
        int background;
        switch (state) {
            case PLAY:
                text = "MW " + modeLabel()
                        + (lastInputLabel != null ? " " + lastInputLabel : "")
                        + " 끄기";
                background = 0xCCB91C1C;
                break;
            case EDIT:
                text = "MW 편집중";
                background = 0xCCD97706;
                break;
            default:
                text = "MW 시작";
                background = 0xCC15803D;
                break;
        }
        if (!text.equals(lastFloatingText)) {
            lastFloatingText = text;
            floatingButton.setText(text);
        }
        if (background != lastFloatingBackground) {
            lastFloatingBackground = background;
            floatingButton.setBackgroundColor(background);
        }
    }

    /** PLAY 중 받은 입력을 MW 버튼 라벨에 1.5초간 표시합니다. (토스트 스팸 방지) */
    private void showInputLabel(String label) {
        if (state != State.PLAY) {
            return;
        }
        lastInputBase = label;
        lastInputLabel = label;
        updateFloatingLabel();
        handler.removeCallbacks(clearInputLabelRunnable);
        handler.postDelayed(clearInputLabelRunnable, 1500);
    }

    /**
     * 키 제스처 실행 결과를 라벨 뒤에 붙입니다. 예: "1·오버레이 ✓".
     * ✓인데 게임이 안 움직이면 점 위치 문제, 취소/실패면 주입 자체 문제로
     * 바로 구분할 수 있습니다. 조준/사격 반복은 스팸 방지를 위해 제외합니다.
     */
    private void showGestureResult(String tag, String suffix) {
        if (state != State.PLAY || lastInputBase == null
                || "aim".equals(tag) || "fireRepeat".equals(tag)
                || "rudderLeft".equals(tag) || "rudderRight".equals(tag)
                || "throttleUp".equals(tag) || "throttleDown".equals(tag)) {
            return;
        }
        lastInputLabel = lastInputBase + " " + suffix;
        updateFloatingLabel();
        handler.removeCallbacks(clearInputLabelRunnable);
        handler.postDelayed(clearInputLabelRunnable, 1500);
    }

    private static String keyDisplayName(int code) {
        switch (code) {
            case KeyEvent.KEYCODE_SPACE:
                return "Space";
            case KeyEvent.KEYCODE_SHIFT_LEFT:
            case KeyEvent.KEYCODE_SHIFT_RIGHT:
                return "Shift";
            case KeyEvent.KEYCODE_CTRL_LEFT:
            case KeyEvent.KEYCODE_CTRL_RIGHT:
                return "Ctrl";
            default:
                String name = KeyEvent.keyCodeToString(code);
                return name.startsWith("KEYCODE_") ? name.substring(8) : name;
        }
    }

    private void removeOverlay() {
        // 오버레이를 내릴 때는 터치 패스스루 상태도 반드시 초기화합니다.
        setTouchPassThrough(false);
        if (windowManager == null) {
            return;
        }
        if (overlay != null) {
            try {
                windowManager.removeView(overlay);
            } catch (Exception ignored) {
            }
            overlay = null;
        }
        // MW 버튼은 꺼진 상태에서도 시작할 수 있게 그대로 둡니다.
    }

    private Point screenSize() {
        if (overlay != null && overlay.getWidth() > 0) {
            return new Point(overlay.getWidth(), overlay.getHeight());
        }
        if (Build.VERSION.SDK_INT >= 30 && windowManager != null) {
            android.graphics.Rect b = windowManager.getMaximumWindowMetrics().getBounds();
            return new Point(b.width(), b.height());
        }
        DisplayMetrics dm = getResources().getDisplayMetrics();
        return new Point(dm.widthPixels, dm.heightPixels);
    }

    // ---------- 제스처 엔진 ----------

    private void enqueueKey(GestureDescription gesture, String tag) {
        enqueueKey(gesture, tag, true);
    }

    /** 키 제스처(이동/무기/클릭 등)를 최우선 큐에 넣습니다. 같은 태그는 중복 방지. */
    private void enqueueKey(GestureDescription gesture, String tag, boolean dropKeyFocus) {
        if (tag != null) {
            if (runningTags.contains(tag)) {
                return;
            }
            for (QueuedGesture q : keyQueue) {
                if (tag.equals(q.tag)) {
                    return;
                }
            }
        }
        if (keyQueue.size() >= 10) {
            keyQueue.poll(); // 오래된 것부터 버림 (조준은 애초에 큐에 없음)
        }
        keyQueue.add(new QueuedGesture(gesture, tag, dropKeyFocus));
        pumpQueue();
    }

    /** 사격 반복 제스처: 조준을 막지 않도록 최신 1개만 유지하고 최하위 우선순위. */
    private void enqueueFireRepeat(GestureDescription gesture) {
        pendingFire = new QueuedGesture(gesture, "fireRepeat");
        pumpQueue();
    }

    private QueuedGesture mergeBatch(java.util.List<QueuedGesture> batch) {
        if (batch.isEmpty()) {
            return null;
        }
        if (batch.size() == 1) {
            return batch.get(0);
        }
        GestureDescription.Builder builder = new GestureDescription.Builder();
        boolean drop = false;
        String tag = "aim";
        for (QueuedGesture q : batch) {
            for (int i = 0; i < q.gesture.getStrokeCount(); i++) {
                builder.addStroke(q.gesture.getStroke(i));
            }
            drop = drop || q.dropKeyFocus;
            if (!"aim".equals(q.tag)) {
                tag = q.tag;
            }
        }
        QueuedGesture merged = new QueuedGesture(builder.build(), tag, drop);
        merged.tags.clear();
        for (QueuedGesture q : batch) {
            merged.tags.addAll(q.tags);
        }
        return merged;
    }

    private void scheduleKeyFocusRestore() {
        handler.removeCallbacks(restoreKeyFocusRunnable);
        if (state == State.PLAY && !keyWindowFocusable) {
            handler.postDelayed(restoreKeyFocusRunnable, 90);
        }
    }

    private void pumpQueue() {
        if (dispatching) {
            return;
        }
        // v0.16: 제스처 사이 8ms는 오버레이를 터치 가능 상태로 둬서
        // 마우스 이동/클릭을 캡처할 틈을 만듭니다. 투과를 계속 유지하면
        // 그 동안 마우스 입력이 앱에 닿지 않아 시점/클릭이 죽습니다.
        long sinceFinish = System.currentTimeMillis() - lastGestureFinishAt;
        if (!motionCapture && lastGestureFinishAt > 0 && sinceFinish < 8) {
            if (!pumpScheduled) {
                pumpScheduled = true;
                handler.postDelayed(() -> {
                    pumpScheduled = false;
                    pumpQueue();
                }, 8 - sinceFinish);
            }
            return;
        }
        // v0.20: 시점 스와이프와 키 탭을 한 제스처의 여러 손가락으로
        // 동시에 쏩니다. 번갈아 쏘면 서로를 막아 둘 다 딜레이가 생깁니다.
        java.util.List<QueuedGesture> batch = new java.util.ArrayList<>();
        if (aimReady) {
            QueuedGesture aim = buildAimGesture();
            aimReady = false;
            if (aim != null) {
                batch.add(aim);
            }
        }
        if (batch.size() < 6 && pendingFire != null) {
            batch.add(pendingFire);
            pendingFire = null;
        }
        while (batch.size() < 6 && !keyQueue.isEmpty()) {
            batch.add(keyQueue.poll());
        }
        QueuedGesture next = mergeBatch(batch);
        if (next == null) {
            setTouchPassThrough(false);
            scheduleKeyFocusRestore();
            return;
        }
        lastWasKeyGesture = !"aim".equals(next.tag) && !"fireRepeat".equals(next.tag);
        final QueuedGesture current = next;
        dispatching = true;
        runningTags.clear();
        runningTags.addAll(current.tags);
        final int generation = ++gestureGeneration;
        // 전체화면 오버레이가 주입 터치를 자기 자신이 받아버리는 문제(v0.4 실기기 확인)를
        // 피하기 위해, 주입 직전에 오버레이/버튼을 터치 불가로 바꾸고
        // 레이아웃이 반영될 시간을 준 뒤 제스처를 실행합니다.
        // v0.12: 키 제스처는 반영 대기를 45ms로 늘려 패스스루가 확실히 적용된 뒤
        // 쏘고, 조준/사격 반복은 반응을 위해 10ms를 유지합니다.
        // 키 캡처 창은 항상 터치 투과라 여기서 건드리지 않습니다.
        boolean passAlreadyOn = touchPassThrough || motionCapture;
        setTouchPassThrough(true);
        boolean alreadyYielded = !keyWindowFocusable;
        if (current.dropKeyFocus) {
            handler.removeCallbacks(restoreKeyFocusRunnable);
            setKeyWindowFocusable(false);
        }
        long settleMs;
        if (current.dropKeyFocus && !alreadyYielded) {
            settleMs = 40; // 처음 게임으로 포커스가 넘어갈 시간
        } else if (passAlreadyOn || alreadyYielded) {
            // 연속 제스처에서는 포커스를 이미 내린 상태라 매번 40ms를
            // 다시 기다리지 않습니다.
            settleMs = 0;
        } else {
            settleMs = 15;
        }
        Runnable dispatchRunnable = () -> {
            if (generation != gestureGeneration) {
                return; // 워치독이 이미 정리한 제스처
            }
            if (state == State.OFF) {
                finishGesture(generation, current.tag, null);
                return;
            }
            boolean ok;
            try {
                ok = dispatchGesture(current.gesture, new GestureResultCallback() {
                    @Override
                    public void onCompleted(GestureDescription gestureDescription) {
                        finishGesture(generation, current.tag, "✓");
                    }

                    @Override
                    public void onCancelled(GestureDescription gestureDescription) {
                        finishGesture(generation, current.tag, "✗취소");
                    }
                }, handler);
            } catch (Exception e) {
                ok = false;
            }
            if (!ok) {
                finishGesture(generation, current.tag, "✗실패");
            }
        };
        if (settleMs == 0) {
            dispatchRunnable.run();
        } else {
            handler.postDelayed(dispatchRunnable, settleMs);
        }
        // 워치독: 콜백이 끝내 안 오면 큐가 영원히 막히지 않게 강제 복구합니다.
        handler.postDelayed(() -> {
            if (generation == gestureGeneration && dispatching) {
                finishGesture(generation, current.tag, "✗시간초과");
            }
        }, settleMs + 1200);
    }

    private void finishGesture(int generation, String tag, String resultSuffix) {
        if (generation != gestureGeneration) {
            return; // 이미 정리된 제스처의 늦은 콜백
        }
        gestureGeneration++;
        // v0.16: 제스처마다 패스스루를 반드시 풉니다. 유지하면 마우스
        // 캡처가 죽어 시점/클릭이 가끔만 되는 회귀가 실기기에서 확인됐습니다.
        setTouchPassThrough(false);
        dispatching = false;
        lastGestureFinishAt = System.currentTimeMillis();
        runningTags.clear();
        if ("✗취소".equals(resultSuffix) || "✗실패".equals(resultSuffix)
                || "✗시간초과".equals(resultSuffix)) {
            aimStroke = null; // 취소된 연속 드래그는 다음 움직임에서 재시작
        }
        if (resultSuffix != null) {
            showGestureResult(tag, resultSuffix);
        }
        // 조타가 계속되는 동안 긴 탭을 바로 이어 붙입니다.
        // 반복 루프만 기다리면 탭 사이 간격이 벌어져 선회가 끊길 수 있습니다.
        if ("✓".equals(resultSuffix) && state == State.PLAY
                && !Config.MODE_HELI.equals(currentMode())
                && rudderDirection != 0
                && (("rudderLeft".equals(tag) && rudderDirection < 0)
                || ("rudderRight".equals(tag) && rudderDirection > 0))) {
            tapPointLong(rudderDirection < 0 ? "rudderLeft" : "rudderRight");
        }
        pumpQueue();
        if (!dispatching) {
            scheduleKeyFocusRestore();
        }
    }

    private GestureDescription tapGesture(float nx, float ny, long durationMs) {
        Point s = screenSize();
        Path path = new Path();
        path.moveTo(nx * s.x, ny * s.y);
        return new GestureDescription.Builder()
                .addStroke(new GestureDescription.StrokeDescription(path, 0, durationMs))
                .build();
    }

    private void tapPoint(String id) {
        tapPoint(id, true);
    }

    private void tapPoint(String id, boolean dropKeyFocus) {
        float[] p = Config.point(this, currentMode(), id);
        enqueueKey(tapGesture(p[0], p[1], 24), id, dropKeyFocus);
    }

    /** 길게 눌러야 먹는 버튼용 (조타/고도 등). v0.39: 100->56ms. */
    private void tapPointLong(String id) {
        float[] p = Config.point(this, currentMode(), id);
        enqueueKey(tapGesture(p[0], p[1], 56), id);
    }

    /**
     * v0.8 함선 스로틀: 실기기 확인 결과 속도 올리기/낮추기는 드래그가 아니라
     * 클릭식이라, v0.7 드래그를 되돌려 셰브론 탭으로 복귀했습니다.
     * W 점(기본 0.135,0.625)/S 점(기본 0.135,0.805)을 110ms 탭하고,
     * 누르고 있으면 50ms 반복 주기마다 다시 탭해 속도 단계가 꾸준히 오릅니다.
     * (같은 태그 중복은 큐에서 걸러져 탭이 겹쳐 쌓이지 않습니다.)
     */
    private void tapThrottle(boolean up) {
        String id = up ? "throttleUp" : "throttleDown";
        float[] p = Config.point(this, Config.MODE_SHIP, id);
        enqueueKey(tapGesture(p[0], p[1], 24), id);
    }

    /** 좌클릭/Space를 누르고 있는 동안의 사격 반복 (조준보다 낮은 우선순위). */
    private void tapFireRepeat() {
        float[] p = Config.point(this, currentMode(), "fire");
        enqueueFireRepeat(tapGesture(p[0], p[1], 28));
    }

    private void swipe(float x1, float y1, float x2, float y2, long durationMs, String tag) {
        Point s = screenSize();
        Path path = new Path();
        path.moveTo(clamp(x1, 0, s.x - 1), clamp(y1, 0, s.y - 1));
        path.lineTo(clamp(x2, 0, s.x - 1), clamp(y2, 0, s.y - 1));
        GestureDescription g = new GestureDescription.Builder()
                .addStroke(new GestureDescription.StrokeDescription(path, 0, durationMs))
                .build();
        enqueueKey(g, tag);
    }

    private static float clamp(float v, float min, float max) {
        return Math.max(min, Math.min(max, v));
    }

    private void setMotionCapture(boolean enable) {
        if (Build.VERSION.SDK_INT < 34) {
            motionCapture = false;
            return;
        }
        try {
            AccessibilityServiceInfo info = getServiceInfo();
            if (info == null) {
                motionCapture = false;
                return;
            }
            info.setMotionEventSources(enable ? InputDevice.SOURCE_MOUSE : 0);
            setServiceInfo(info);
            motionCapture = enable;
            // v0.40: PLAY 시작 시점에는 오버레이 레이아웃이 motionCapture를
            // 켜기 전에 적용돼 있어, 여기서 다시 적용하지 않으면 전체화면
            // 오버레이가 터치 가능 상태로 남아 시작해도 입력이 막힙니다.
            if (overlay != null && windowManager != null) {
                try {
                    windowManager.updateViewLayout(overlay, overlayParams());
                } catch (Exception ignored) {
                }
            }
            lastMotionX = -1f;
            lastMotionY = -1f;
            motionPrimaryDown = false;
            motionSecondaryDown = false;
        } catch (Exception e) {
            motionCapture = false;
        }
    }

    @Override
    public void onMotionEvent(MotionEvent event) {
        if (state != State.PLAY) {
            return;
        }
        int action = event.getActionMasked();
        float x = event.getX();
        float y = event.getY();
        if (pointerCaptured) {
            return; // 상대 이동은 onCapturedPointerEvent가 맡습니다
        }
        if (action == MotionEvent.ACTION_HOVER_MOVE
                || action == MotionEvent.ACTION_MOVE) {
            if (lastMotionX >= 0f) {
                float dx = x - lastMotionX;
                float dy = y - lastMotionY;
                if (Math.abs(dx) < 800f && Math.abs(dy) < 800f
                        && (dx != 0f || dy != 0f)) {
                    onMouseMove(dx, dy);
                }
            }
            lastMotionX = x;
            lastMotionY = y;
        } else if (action == MotionEvent.ACTION_SCROLL) {
            float v = event.getAxisValue(MotionEvent.AXIS_VSCROLL);
            if (v != 0f) {
                onMouseWheel(v);
            }
        } else if (action == MotionEvent.ACTION_BUTTON_PRESS
                || action == MotionEvent.ACTION_BUTTON_RELEASE) {
            boolean down = action == MotionEvent.ACTION_BUTTON_PRESS;
            int button = event.getActionButton();
            lastMotionX = x;
            lastMotionY = y;
            if (button == MotionEvent.BUTTON_PRIMARY
                    && down != motionPrimaryDown) {
                motionPrimaryDown = down;
                onMouseButton(MotionEvent.BUTTON_PRIMARY, down);
            } else if (button == MotionEvent.BUTTON_SECONDARY
                    && down != motionSecondaryDown) {
                motionSecondaryDown = down;
                onMouseButton(MotionEvent.BUTTON_SECONDARY, down);
            }
        }
    }

    // ---------- 마우스 ----------

    @Override
    public void onMouseMove(float dx, float dy) {
        if (state != State.PLAY) {
            return;
        }
        aimDx += dx;
        aimDy += dy;
        if (motionCapture) {
            aimReady = true;
            pumpQueue();
        } else if (!aimFlushScheduled) {
            aimFlushScheduled = true;
            handler.postDelayed(this::flushAim, 8);
        }
    }

    private void flushAim() {
        aimFlushScheduled = false;
        if (state != State.PLAY) {
            aimDx = 0;
            aimDy = 0;
            return;
        }
        aimReady = true;
        pumpQueue();
    }

    /**
     * v0.19: 연속 드래그는 구간 주입 중 마우스 캡처가 끊겨 움직임이
     * 쌓였다 확 튀는 회귀가 실기기에서 확인돼, 정중앙 시작 스와이프로
     * 되돌렸습니다. 대신 대기 시간을 전부 줄였습니다:
     * 플러시 4ms + 캡처 4ms + 투과 전환 10ms + 스와이프 16ms.
     */
    private QueuedGesture buildAimGesture() {
        float[] d = computeAimDelta();
        if (d == null) {
            return null;
        }
        Point s = screenSize();
        float cx = s.x * 0.50f;
        float cy = s.y * 0.50f;
        if (!motionCapture) {
            Path path = new Path();
            path.moveTo(clamp(cx, 0, s.x - 1), clamp(cy, 0, s.y - 1));
            path.lineTo(clamp(cx + d[0], 0, s.x - 1), clamp(cy + d[1], 0, s.y - 1));
            GestureDescription g = new GestureDescription.Builder()
                    .addStroke(new GestureDescription.StrokeDescription(path, 0, 16))
                    .build();
            return new QueuedGesture(g, "aim");
        }
        // v0.23: 손가락을 붙인 채 이어 붙이는 연속 드래그.
        // 중심에서 너무 멀어지면 떼고 다음 움직임에서 중심부터 다시 시작.
        if (aimStroke != null
                && Math.hypot(aimFingerX - cx, aimFingerY - cy) > s.x * 0.38f) {
            QueuedGesture end = endAimStrokeGesture();
            aimDx += d[0] / Math.max(1f, Config.sensitivity(this));
            aimDy += d[1] / Math.max(1f, Config.sensitivity(this));
            aimReady = true;
            return end;
        }
        float startX = aimStroke == null ? cx : aimFingerX;
        float startY = aimStroke == null ? cy : aimFingerY;
        float endX = clamp(startX + d[0], 0, s.x - 1);
        float endY = clamp(startY + d[1], 0, s.y - 1);
        Path path = new Path();
        path.moveTo(startX, startY);
        path.lineTo(endX, endY);
        GestureDescription.StrokeDescription stroke = aimStroke == null
                ? new GestureDescription.StrokeDescription(path, 0, 8, true)
                : aimStroke.continueStroke(path, 0, 8, true);
        aimStroke = stroke;
        aimFingerX = endX;
        aimFingerY = endY;
        handler.removeCallbacks(aimIdleEndRunnable);
        handler.postDelayed(aimIdleEndRunnable, 120);
        GestureDescription g = new GestureDescription.Builder()
                .addStroke(stroke)
                .build();
        return new QueuedGesture(g, "aim");
    }

    private QueuedGesture endAimStrokeGesture() {
        if (aimStroke == null) {
            return null;
        }
        Path path = new Path();
        path.moveTo(aimFingerX, aimFingerY);
        path.lineTo(aimFingerX, aimFingerY);
        GestureDescription.StrokeDescription end =
                aimStroke.continueStroke(path, 0, 8, false);
        aimStroke = null;
        handler.removeCallbacks(aimIdleEndRunnable);
        GestureDescription g = new GestureDescription.Builder()
                .addStroke(end)
                .build();
        return new QueuedGesture(g, "aim");
    }

    private void endAimStroke() {
        QueuedGesture end = endAimStrokeGesture();
        if (end != null) {
            keyQueue.addFirst(end);
        }
    }

    private float[] computeAimDelta() {
        float rawDx = aimDx;
        float rawDy = aimDy;
        double len = Math.hypot(rawDx, rawDy);
        if (len < 1.5) {
            return null;
        }
        aimDx = 0;
        aimDy = 0;
        // v0.21: 감도 = 실효 배율. 가속 없이 움직인 만큼만 돌아갑니다.
        double gain = Config.sensitivity(this);
        float dx = (float) (rawDx * gain * (Config.invertX(this) ? -1f : 1f));
        float dy = (float) (rawDy * gain * (Config.invertY(this) ? -1f : 1f));
        Point s = screenSize();
        float maxLen = s.x * 0.48f;
        float outLen = (float) Math.hypot(dx, dy);
        if (outLen > maxLen) {
            dx = dx / outLen * maxLen;
            dy = dy / outLen * maxLen;
        }
        return new float[]{dx, dy};
    }

    @Override
    public void onMouseButton(int button, boolean down) {
        if (state != State.PLAY) {
            return;
        }
        if (button == MotionEvent.BUTTON_PRIMARY) {
            mouseFireHeld = down;
            if (down) {
                showInputLabel("좌클릭");
                float[] p = Config.point(this, currentMode(), "fire");
                QueuedGesture fire = new QueuedGesture(
                        tapGesture(p[0], p[1], 32), "fire", false);
                keyQueue.addFirst(fire);
                pumpQueue();
            }
        } else if (button == MotionEvent.BUTTON_SECONDARY && down) {
            showInputLabel("우클릭");
            tapPoint("binoculars", true);
        }
    }

    @Override
    public void onMouseWheel(float delta) {
        if (state != State.PLAY) {
            return;
        }
        // v0.21: 휠은 무기 전환이 아니라 줌입니다. 게임 기본 휠 줌을
        // 오버레이가 가로채므로, 두 손가락 핀치로 줌을 재현합니다.
        // 휠 위 = 확대(벌리기), 휠 아래 = 축소(모으기).
        pinchZoom(delta > 0);
    }

    private void pinchZoom(boolean zoomIn) {
        Point s = screenSize();
        float cx = s.x * 0.50f;
        float cy = s.y * 0.50f;
        float near = s.x * 0.06f;
        float far = s.x * 0.16f;
        float from = zoomIn ? near : far;
        float to = zoomIn ? far : near;
        Path left = new Path();
        left.moveTo(cx - from, cy);
        left.lineTo(cx - to, cy);
        Path right = new Path();
        right.moveTo(cx + from, cy);
        right.lineTo(cx + to, cy);
        GestureDescription g = new GestureDescription.Builder()
                .addStroke(new GestureDescription.StrokeDescription(left, 0, 72))
                .addStroke(new GestureDescription.StrokeDescription(right, 0, 72))
                .build();
        enqueueKey(g, "wheelZoom", false);
    }

    @Override
    public void onEditDrag(float x, float y, boolean finished) {
        if (state != State.EDIT || overlay == null) {
            return;
        }
        int w = overlay.getWidth();
        int h = overlay.getHeight();
        if (w == 0 || h == 0) {
            return;
        }
        if (dragPoint == null) {
            float best = Float.MAX_VALUE;
            for (Config.PointDef def : overlay.visiblePoints()) {
                float[] p = Config.point(this, def.context, def.id);
                float d = (float) Math.hypot(p[0] * w - x, p[1] * h - y);
                if (d < best) {
                    best = d;
                    dragPoint = def;
                }
            }
            if (best > 160f) {
                dragPoint = null;
                return;
            }
        }
        Config.setPoint(this, dragPoint.context, dragPoint.id, x / w, y / h);
        overlay.refresh();
        if (finished) {
            dragPoint = null;
        }
    }

    @Override
    public void onEditStart() {
        setState(State.PLAY);
    }

    @Override
    public void onEditStop() {
        setState(State.OFF);
    }

    /** 편집 모드 'W 테스트': 편집 오버레이를 잠시 투과시켜 W 스로틀 탭을 실제 실행. */
    @Override
    public void onEditTestThrottle() {
        if (state != State.EDIT) {
            return;
        }
        tapThrottle(true);
        Toast.makeText(this, "W 테스트 실행 — 게임 속도 표시가 오르는지 확인하세요.",
                Toast.LENGTH_SHORT).show();
    }


    // ---------- 키보드 ----------

    @Override
    protected boolean onKeyEvent(KeyEvent event) {
        return handleKeyEventInternal(event, "접근성");
    }

    /** 오버레이 창이 직접 받은 키 이벤트 경로. */
    @Override
    public boolean onOverlayKeyEvent(KeyEvent event) {
        return handleKeyEventInternal(event, "오버레이");
    }

    /**
     * 접근성/오버레이 두 키 경로 공통 처리.
     * 같은 키가 60ms 안에 두 경로로 중복 도착하면 1회만 실행합니다.
     * 길게 누름 반복(repeatCount>0)은 held 유지용으로만 쓰고 재실행하지
     * 않으므로, 숫자 키를 길게 눌러도 무장 탭이 반복 실행되지 않고
     * 짧게 연타하면(60ms 이상 간격) 매번 실행됩니다.
     * 키코드가 매핑 대상이 아니어도 unicodeChar가 한글 자모(ㅈ 등)로 오면
     * 두벌식 기준으로 같은 영문 키로 매핑합니다.
     */
    private boolean handleKeyEventInternal(KeyEvent event, String source) {
        int code = event.getKeyCode();
        boolean down = event.getAction() == KeyEvent.ACTION_DOWN;
        boolean up = event.getAction() == KeyEvent.ACTION_UP;

        if (code == KeyEvent.KEYCODE_F3 || code == KeyEvent.KEYCODE_F2) {
            if (down && event.getRepeatCount() == 0) {
                long now = System.currentTimeMillis();
                // 두 경로로 중복 도착해 토글이 두 번 되는 것 방지
                if (now - lastToggleAt >= 300) {
                    lastToggleAt = now;
                    if (code == KeyEvent.KEYCODE_F3) {
                        setState(state == State.OFF ? State.PLAY : State.OFF);
                    } else {
                        toggleControlState();
                    }
                }
            }
            return true;
        }
        if (state != State.PLAY) {
            return false;
        }

        // unicodeChar 자모 폴백: 키코드로 못 잡은 경우에만 적용합니다.
        char unicodeChar = 0;
        if (!isMappedKey(code)) {
            int uni = event.getUnicodeChar(event.getMetaState())
                    & 0x7FFFFFFF; // 결합 악센트 플래그 제거
            if (uni > 0 && uni <= 0xFFFF) {
                int mappedCode = OverlayView.charToKeyCode((char) uni);
                if (mappedCode != KeyEvent.KEYCODE_UNKNOWN && isMappedKey(mappedCode)) {
                    unicodeChar = (char) uni;
                    code = mappedCode;
                }
            }
        }

        if (up) {
            heldKeys.remove(code);
            heldKeySeenAt.remove(code);
            if (code == KeyEvent.KEYCODE_CTRL_LEFT
                    || code == KeyEvent.KEYCODE_CTRL_RIGHT) {
                // Ctrl을 떼도 Ctrl+A/D 고정 조타는 유지됩니다.
                ctrlHeld = false;
            } else if (code == KeyEvent.KEYCODE_A
                    || code == KeyEvent.KEYCODE_D) {
                if (latchedRudderDirection != 0 || manualRudderSuppressed) {
                    if (code == KeyEvent.KEYCODE_A) {
                        plainRudderLeftHeld = false;
                    } else {
                        plainRudderRightHeld = false;
                    }
                    if (!plainRudderLeftHeld && !plainRudderRightHeld) {
                        manualRudderSuppressed = false;
                    }
                } else {
                    // 제스처 주입으로 키 캡처 창 포커스를 내릴 때 가짜
                    // UP이 먼저 올 수 있어, 반복 신호가 다시 오는지
                    // 300ms 기다린 뒤 수동 조타를 멈춥니다.
                    handler.removeCallbacks(manualRudderStopRunnable);
                    handler.postDelayed(manualRudderStopRunnable, 300);
                }
            }
            if (code == KeyEvent.KEYCODE_SPACE) {
                spaceFireHeld = false;
            }
            return isMappedKey(code);
        }
        if (!down) {
            return false;
        }
        boolean mapped = isMappedKey(code);
        if (mapped) {
            heldKeys.add(code);
            heldKeySeenAt.put(code, System.currentTimeMillis());
        }
        // Ctrl+A/D는 고정 조타 토글, 일반 A/D는 누르는 동안 수동 조타입니다.
        // A/D를 먼저 누른 뒤 Ctrl을 눌러도, Ctrl을 먼저 누른 뒤 A/D를
        // 눌러도 같은 조합으로 처리됩니다.
        if (code == KeyEvent.KEYCODE_CTRL_LEFT
                || code == KeyEvent.KEYCODE_CTRL_RIGHT) {
            ctrlHeld = true;
            ctrlSeenAt = System.currentTimeMillis();
            if (event.getRepeatCount() == 0
                    && !Config.MODE_HELI.equals(currentMode())
                    && (heldKeys.contains(KeyEvent.KEYCODE_A)
                    || heldKeys.contains(KeyEvent.KEYCODE_D))) {
                int direction;
                if (heldKeys.contains(KeyEvent.KEYCODE_A)
                        && heldKeys.contains(KeyEvent.KEYCODE_D)) {
                    direction = lastRudderKeyPressed == KeyEvent.KEYCODE_D ? 1 : -1;
                } else {
                    direction = heldKeys.contains(KeyEvent.KEYCODE_A) ? -1 : 1;
                }
                toggleLatchedRudder(direction);
            }
        } else if (code == KeyEvent.KEYCODE_A || code == KeyEvent.KEYCODE_D) {
            long eventNow = System.currentTimeMillis();
            if (event.isCtrlPressed()) {
                ctrlHeld = true;
                ctrlSeenAt = eventNow;
            } else if (ctrlHeld && eventNow - ctrlSeenAt > 700) {
                // Ctrl UP을 놓친 상태가 일반 A/D까지 조합으로 만들지 않게 합니다.
                ctrlHeld = false;
            }
            boolean shipMode = !Config.MODE_HELI.equals(currentMode());
            if (event.getRepeatCount() == 0) {
                lastRudderKeyPressed = code;
                if (shipMode && ctrlHeld) {
                    toggleLatchedRudder(code == KeyEvent.KEYCODE_A ? -1 : 1);
                } else if (shipMode) {
                    startPlainRudder(code);
                }
            } else if (ctrlHeld) {
                // 고정 조타 중 반복 신호는 토글하지 않습니다.
            } else if (shipMode && !manualRudderSuppressed) {
                long nowMs = System.currentTimeMillis();
                if (code == KeyEvent.KEYCODE_A) {
                    plainRudderLeftHeld = true;
                    plainRudderLeftSeenAt = nowMs;
                } else {
                    plainRudderRightHeld = true;
                    plainRudderRightSeenAt = nowMs;
                }
                handler.removeCallbacks(manualRudderStopRunnable);
                if (manualRudderDirection == 0) {
                    recomputeManualRudderDirection();
                }
            }
        }
        if (event.getRepeatCount() > 0) {
            return mapped;
        }
        long now = System.currentTimeMillis();
        Long last = lastAcceptedDownAt.get(code);
        boolean duplicate = last != null && now - last < 30;
        if (!duplicate && mapped) {
            // 진단: 어느 경로로 왔는지 라벨에 표시 (예: Ctrl+A·오버레이)
            // 볼륨 키 같은 미매핑 키는 라벨을 덮지 않게 표시하지 않습니다.
            String displayName = keyDisplayName(code);
            if ((code == KeyEvent.KEYCODE_A || code == KeyEvent.KEYCODE_D)
                    && ctrlHeld) {
                int direction = code == KeyEvent.KEYCODE_A ? -1 : 1;
                displayName = "Ctrl+" + displayName
                        + (latchedRudderDirection == direction ? " 고정" : " 해제");
            } else if (code == KeyEvent.KEYCODE_SPACE
                    && !Config.MODE_HELI.equals(currentMode())
                    && rudderDirection != 0) {
                displayName = "Space 조타 취소";
            } else if ((code == KeyEvent.KEYCODE_CTRL_LEFT
                    || code == KeyEvent.KEYCODE_CTRL_RIGHT)
                    && (heldKeys.contains(KeyEvent.KEYCODE_A)
                    || heldKeys.contains(KeyEvent.KEYCODE_D))) {
                int direction = latchedRudderDirection != 0
                        ? latchedRudderDirection
                        : (heldKeys.contains(KeyEvent.KEYCODE_A) ? -1 : 1);
                displayName = direction < 0 ? "Ctrl+A" : "Ctrl+D";
                displayName += latchedRudderDirection == direction ? " 고정" : " 해제";
            }
            if (unicodeChar >= 0x3131 && unicodeChar <= 0x318E) {
                showInputLabel(unicodeChar + "→" + displayName + "·" + source);
            } else {
                showInputLabel(displayName + "·" + source);
            }
            lastAcceptedDownAt.put(code, now);
            performKeyPress(code);
        }
        return mapped;
    }

    private boolean isMappedKey(int code) {
        switch (code) {
            case KeyEvent.KEYCODE_W:
            case KeyEvent.KEYCODE_A:
            case KeyEvent.KEYCODE_S:
            case KeyEvent.KEYCODE_D:
            case KeyEvent.KEYCODE_Q:
            case KeyEvent.KEYCODE_E:
            case KeyEvent.KEYCODE_R:
            case KeyEvent.KEYCODE_F:
            case KeyEvent.KEYCODE_Z:
            case KeyEvent.KEYCODE_X:
            case KeyEvent.KEYCODE_C:
            case KeyEvent.KEYCODE_SPACE:
            case KeyEvent.KEYCODE_SHIFT_LEFT:
            case KeyEvent.KEYCODE_SHIFT_RIGHT:
            case KeyEvent.KEYCODE_CTRL_LEFT:
            case KeyEvent.KEYCODE_CTRL_RIGHT:
            case KeyEvent.KEYCODE_1:
            case KeyEvent.KEYCODE_2:
            case KeyEvent.KEYCODE_3:
            case KeyEvent.KEYCODE_4:
            case KeyEvent.KEYCODE_5:
            case KeyEvent.KEYCODE_6:
            case KeyEvent.KEYCODE_7:
                return true;
            default:
                return false;
        }
    }

    /** 키를 처음 눌렀을 때 1회 동작 */
    private void performKeyPress(int code) {
        boolean heli = Config.MODE_HELI.equals(currentMode());
        switch (code) {
            case KeyEvent.KEYCODE_SHIFT_LEFT:
            case KeyEvent.KEYCODE_SHIFT_RIGHT:
                tapPoint("binoculars");
                break;
            case KeyEvent.KEYCODE_Q:
                tapPoint("view");
                break;
            case KeyEvent.KEYCODE_1:
                tapPoint("weapon1");
                break;
            case KeyEvent.KEYCODE_2:
                tapPoint("weapon2");
                break;
            case KeyEvent.KEYCODE_3:
                tapPoint("weapon3");
                break;
            case KeyEvent.KEYCODE_4:
                tapPoint("weapon4");
                break;
            case KeyEvent.KEYCODE_5:
                tapPoint("weapon5");
                break;
            case KeyEvent.KEYCODE_6:
                tapPoint("weapon6");
                break;
            case KeyEvent.KEYCODE_7:
                tapPoint("weapon7");
                break;
            case KeyEvent.KEYCODE_SPACE:
                if (heli) {
                    tapPoint("flare");
                } else if (!cancelRudder()) {
                    // 조타 중이 아닐 때만 기존처럼 Space 사격으로 씁니다.
                    spaceFireHeld = true;
                    tapPoint("fire");
                }
                break;
            case KeyEvent.KEYCODE_E:
                if (heli) {
                    tapPoint("returnShip");
                    setControlState(Config.MODE_SHIP, "🚢 함선 조종 중");
                } else {
                    tapPoint("heli");
                    setControlState(Config.MODE_HELI, "🚁 헬기 조종 중 — E 함선 복귀, F2 상태 보정");
                }
                break;
            case KeyEvent.KEYCODE_R:
                if (heli) {
                    tapPointLong("altitudeUp");
                } else {
                    tapPoint("aircraft");
                }
                break;
            case KeyEvent.KEYCODE_F:
                if (heli) {
                    tapPointLong("altitudeDown");
                } else {
                    tapPoint("consumable2");
                }
                break;
            case KeyEvent.KEYCODE_Z:
                if (!heli) tapPoint("consumable1");
                break;
            case KeyEvent.KEYCODE_X:
                if (!heli) tapPoint("consumable2");
                break;
            case KeyEvent.KEYCODE_C:
                if (!heli) tapPoint("consumable3");
                break;
            case KeyEvent.KEYCODE_A:
            case KeyEvent.KEYCODE_D:
                performMovementOnce();
                break;
            case KeyEvent.KEYCODE_W:
            case KeyEvent.KEYCODE_S:
                performMovementOnce();
                break;
            default:
                break;
        }
    }

    /** 누르고 있는 동안 반복되는 동작 (100ms 간격) */
    private void performHeldActions() {
        if (mouseFireHeld || spaceFireHeld) {
            tapFireRepeat();
        }
        boolean heli = Config.MODE_HELI.equals(currentMode());
        if (heli) {
            if (heldKeys.contains(KeyEvent.KEYCODE_R)) {
                tapPointLong("altitudeUp");
            }
            if (heldKeys.contains(KeyEvent.KEYCODE_F)) {
                tapPointLong("altitudeDown");
            }
        }
        if (heldKeys.contains(KeyEvent.KEYCODE_W)
                || heldKeys.contains(KeyEvent.KEYCODE_S)
                || rudderDirection != 0
                || (heli && (heldKeys.contains(KeyEvent.KEYCODE_A)
                || heldKeys.contains(KeyEvent.KEYCODE_D)))) {
            performMovementOnce();
        }
    }

    private void performMovementOnce() {
        boolean heli = Config.MODE_HELI.equals(currentMode());
        if (!heli) {
            if (heldKeys.contains(KeyEvent.KEYCODE_W)) tapThrottle(true);
            if (heldKeys.contains(KeyEvent.KEYCODE_S)) tapThrottle(false);
            if (rudderDirection < 0) tapPointLong("rudderLeft");
            if (rudderDirection > 0) tapPointLong("rudderRight");
            return;
        }
        // 헬기: 조이스틱 중심에서 방향으로 스와이프 (대각선 지원)
        float dx = 0f;
        float dy = 0f;
        if (heldKeys.contains(KeyEvent.KEYCODE_W)) dy -= 1f;
        if (heldKeys.contains(KeyEvent.KEYCODE_S)) dy += 1f;
        if (heldKeys.contains(KeyEvent.KEYCODE_A)) dx -= 1f;
        if (heldKeys.contains(KeyEvent.KEYCODE_D)) dx += 1f;
        if (dx == 0f && dy == 0f) {
            return;
        }
        float len = (float) Math.hypot(dx, dy);
        dx /= len;
        dy /= len;
        Point s = screenSize();
        float[] c = Config.point(this, currentMode(), "joystick");
        float cx = c[0] * s.x;
        float cy = c[1] * s.y;
        float radius = s.x * 0.075f;
        swipe(cx, cy, cx + dx * radius, cy + dy * radius, 56, "heliJoystick");
    }
}
