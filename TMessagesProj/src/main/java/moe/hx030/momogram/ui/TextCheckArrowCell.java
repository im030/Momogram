// Mixed-license file: derived in part from upstream code (GPL — see LICENSE).
// Portions copyright (c) 2026 im030 are additionally offered under the Affero
// Copyleft + NO CLAUDE License (AGPLNC-1.0, see LICENSE.AGPLNC), whose Section 14
// excludes Anthropic and its related parties from those portions.
package moe.hx030.momogram.ui;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.SimpleTextView;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ActionBar.ThemeBind;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.Switch;

/**
 * Reusable settings row laid out as: [option text > | (toggle)].
 *
 * The trailing zone holds a decorative chevron, a vertical splitter and a
 * {@link Switch}. The switch itself does not consume touches, so the whole row
 * receives the list item click; use {@link #isToggleHit(float)} inside the
 * click callback to split the touch into "toggle" vs "row action" zones.
 */
public class TextCheckArrowCell extends FrameLayout {

    public int itemId;

    private SimpleTextView textView;
    private TextView valueTextView;
    private ImageView arrowView;
    private View splitterView;
    public Switch checkBox;

    private boolean needDivider;
    private boolean hasValue;
    private int height = 50;
    private int padding = 21;
    private Theme.ResourcesProvider resourcesProvider;

    // trailing zone geometry (dp), mirrored for RTL:
    // switch occupies [w-59, w-22], splitter [w-71, w-69], arrow [w-105, w-81],
    // text trailing margin = 109
    private static final int SWITCH_RIGHT_MARGIN = 22;
    private static final int SPLITTER_RIGHT_MARGIN = 69;
    private static final int ARROW_RIGHT_MARGIN = 81;
    private static final int TEXT_END_INSET = 109;

    boolean attached;

    public TextCheckArrowCell(Context context) {
        this(context, null);
    }

    public TextCheckArrowCell(Context context, Theme.ResourcesProvider resourcesProvider) {
        super(context);
        this.resourcesProvider = resourcesProvider;

        textView = new SimpleTextView(context);
        ThemeBind.textColor(textView, Theme.key_windowBackgroundWhiteBlackText, resourcesProvider);
        textView.setTextSize(16);
        textView.setMaxLines(1);
        textView.setGravity((LocaleController.isRTL ? Gravity.RIGHT : Gravity.LEFT) | Gravity.CENTER_VERTICAL);
        addView(textView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT,
                (LocaleController.isRTL ? Gravity.RIGHT : Gravity.LEFT) | Gravity.TOP,
                LocaleController.isRTL ? padding : padding, 0, LocaleController.isRTL ? TEXT_END_INSET : TEXT_END_INSET, 0));

        valueTextView = new TextView(context);
        ThemeBind.textColor(valueTextView, Theme.key_windowBackgroundWhiteGrayText2, resourcesProvider);
        valueTextView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
        valueTextView.setGravity(LocaleController.isRTL ? Gravity.RIGHT : Gravity.LEFT);
        valueTextView.setLines(1);
        valueTextView.setMaxLines(1);
        valueTextView.setSingleLine(true);
        valueTextView.setPadding(0, 0, 0, 0);
        valueTextView.setEllipsize(TextUtils.TruncateAt.END);
        valueTextView.setVisibility(GONE);
        addView(valueTextView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT,
                (LocaleController.isRTL ? Gravity.RIGHT : Gravity.LEFT) | Gravity.TOP,
                LocaleController.isRTL ? padding : padding, 35, LocaleController.isRTL ? TEXT_END_INSET : TEXT_END_INSET, 0));

        arrowView = new ImageView(context);
        arrowView.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        arrowView.setImageResource(R.drawable.round_keyboard_arrow_right_24);
        arrowView.setScaleX(LocaleController.isRTL ? -1f : 1f);
        ThemeBind.colorFilter(arrowView, Theme.key_windowBackgroundWhiteGrayIcon, resourcesProvider, PorterDuff.Mode.SRC_IN);
        addView(arrowView, LayoutHelper.createFrame(24, 24,
                (LocaleController.isRTL ? Gravity.LEFT : Gravity.RIGHT) | Gravity.CENTER_VERTICAL,
                LocaleController.isRTL ? ARROW_RIGHT_MARGIN : 0, 0, LocaleController.isRTL ? 0 : ARROW_RIGHT_MARGIN, 0));

        splitterView = new View(context);
        ThemeBind.backgroundColor(splitterView, Theme.key_windowBackgroundWhiteGrayIcon, resourcesProvider);
        addView(splitterView, LayoutHelper.createFrame(2, 20,
                (LocaleController.isRTL ? Gravity.LEFT : Gravity.RIGHT) | Gravity.CENTER_VERTICAL,
                LocaleController.isRTL ? SPLITTER_RIGHT_MARGIN : 0, 0, LocaleController.isRTL ? 0 : SPLITTER_RIGHT_MARGIN, 0));

        checkBox = new Switch(context, resourcesProvider);
        checkBox.setColors(Theme.key_switchTrack, Theme.key_switchTrackChecked, Theme.key_windowBackgroundWhite, Theme.key_windowBackgroundWhite);
        addView(checkBox, LayoutHelper.createFrame(37, 20,
                (LocaleController.isRTL ? Gravity.LEFT : Gravity.RIGHT) | Gravity.CENTER_VERTICAL,
                SWITCH_RIGHT_MARGIN, 0, SWITCH_RIGHT_MARGIN, 0));

        setClipChildren(false);
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        super.onMeasure(
                MeasureSpec.makeMeasureSpec(MeasureSpec.getSize(widthMeasureSpec), MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(dp(hasValue ? 64 : height) + (needDivider ? 3 : 0), MeasureSpec.EXACTLY));
    }

    public void setDivider(boolean divider) {
        needDivider = divider;
        setWillNotDraw(!divider);
    }

    public void setTextAndCheck(CharSequence text, CharSequence subtitle, boolean checked, boolean divider) {
        textView.setText(text);
        hasValue = subtitle != null && !TextUtils.isEmpty(subtitle.toString());
        if (hasValue) {
            valueTextView.setText(subtitle);
            valueTextView.setVisibility(VISIBLE);
        } else {
            valueTextView.setText(null);
            valueTextView.setVisibility(GONE);
        }
        LayoutParams layoutParams = (LayoutParams) textView.getLayoutParams();
        if (hasValue) {
            layoutParams.height = LayoutParams.WRAP_CONTENT;
            layoutParams.topMargin = dp(10);
        } else {
            layoutParams.height = LayoutParams.MATCH_PARENT;
            layoutParams.topMargin = 0;
        }
        textView.setLayoutParams(layoutParams);

        checkBox.setChecked(checked, attached);
        needDivider = divider;
        setWillNotDraw(!divider);
        requestLayout();
    }

    public void setChecked(boolean checked) {
        checkBox.setChecked(checked, true);
    }

    public boolean isChecked() {
        return checkBox.isChecked();
    }

    public Switch getCheckBox() {
        return checkBox;
    }

    /**
     * True when a touch at the given x-coordinate (relative to this cell) falls
     * into the toggle zone (switch area, mirrored for RTL, with a small slop).
     */
    public boolean isToggleHit(float x) {
        final float slop = dp(8);
        if (LocaleController.isRTL) {
            // switch occupies [dp(22), dp(59)] from the leading edge
            return x <= dp(59) + slop;
        }
        // switch occupies [width - dp(59), width - dp(22)]
        return x >= getWidth() - dp(59) - slop;
    }

    @Override
    public void setEnabled(boolean enabled) {
        super.setEnabled(enabled);
        checkBox.setEnabled(enabled);
        final float alpha = enabled ? 1.0f : 0.5f;
        textView.setAlpha(alpha);
        valueTextView.setAlpha(alpha);
        arrowView.setAlpha(alpha);
        splitterView.setAlpha(alpha);
    }

    public SimpleTextView getTextView() {
        return textView;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (needDivider) {
            Paint dividerPaint = resourcesProvider != null ? resourcesProvider.getPaint(Theme.key_paint_divider) : Theme.dividerPaint;
            if (dividerPaint != null) {
                canvas.drawLine(LocaleController.isRTL ? 0 : dp(20), getMeasuredHeight() - 1,
                        getMeasuredWidth() - (LocaleController.isRTL ? dp(20) : 0), getMeasuredHeight() - 1, dividerPaint);
            }
        }
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        attached = true;
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        attached = false;
    }

    @Override
    public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
        super.onInitializeAccessibilityNodeInfo(info);
        info.setClassName("android.widget.Switch");
        info.setCheckable(true);
        info.setChecked(checkBox.isChecked());
        StringBuilder sb = new StringBuilder();
        sb.append(textView.getText());
        if (hasValue) {
            sb.append('\n');
            sb.append(valueTextView.getText());
        }
        info.setContentDescription(sb);
    }
}