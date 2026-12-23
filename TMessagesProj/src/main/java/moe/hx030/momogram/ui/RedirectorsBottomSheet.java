// Mixed-license file: derived in part from upstream code (GPL — see LICENSE).
// Portions copyright (c) 2026 im030 are additionally offered under the Affero
// Copyleft + NO CLAUDE License (AGPLNC-1.0, see LICENSE.AGPLNC), whose Section 14
// excludes Anthropic and its related parties from those portions.
package moe.hx030.momogram.ui;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.getString;

import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.ForegroundColorSpan;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.CheckBoxCell;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.BottomSheetWithRecyclerListView;
import org.telegram.ui.Components.EditTextBoldCursor;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.Premium.boosts.cells.selector.SelectorBtnCell;
import org.telegram.ui.Components.RecyclerListView;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import moe.hx030.momogram.MomoConfig;
import moe.hx030.momogram.util.RedirectRule;
import moe.hx030.momogram.util.UrlRedirector;

/**
 * Management UI for the enhanced redirectors feature: lists the built-in
 * twitter/x rule (read-only) and the user-defined custom rules, with add,
 * edit and remove. Opened from the "Clean up URLs in chat" settings row.
 */
public class RedirectorsBottomSheet extends BottomSheetWithRecyclerListView {
    private UniversalAdapter adapter;

    final private SelectorBtnCell buttonContainer;
    final private TextView actionButton;

    public RedirectorsBottomSheet(BaseFragment fragment) {
        super(fragment.getContext(), fragment, false, false, false, true, BottomSheetWithRecyclerListView.ActionBarType.SLIDING, fragment.getResourceProvider());
        setShowHandle(true);
        fixNavigationBar();
        this.takeTranslationIntoAccount = true;
        recyclerListView.setPadding(backgroundPaddingLeft, headerTotalHeight, backgroundPaddingLeft, dp(68));
        recyclerListView.setOnItemClickListener((view, position, x, y) -> {
            UItem item = adapter.getItem(position - 1);
            if (item == null || !(item.object instanceof RedirectRule)) return;
            RedirectRule rule = (RedirectRule) item.object;
            if (rule.getBuiltin()) {
                showBuiltinDialog(rule);
                return;
            }
            showEditDialog(rule);
        });

        buttonContainer = new SelectorBtnCell(getContext(), resourcesProvider, null);
        buttonContainer.setClickable(true);
        buttonContainer.setOrientation(LinearLayout.VERTICAL);
        buttonContainer.setPadding(dp(10), dp(10), dp(10), dp(10));
        buttonContainer.setBackgroundColor(Theme.getColor(Theme.key_dialogBackground, resourcesProvider));

        actionButton = new TextView(getContext());
        actionButton.setLines(1);
        actionButton.setSingleLine(true);
        actionButton.setEllipsize(TextUtils.TruncateAt.END);
        actionButton.setGravity(Gravity.CENTER);
        actionButton.setTextColor(Theme.getColor(Theme.key_featuredStickers_buttonText));
        actionButton.setTypeface(AndroidUtilities.bold());
        actionButton.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
        actionButton.setText(getString(R.string.AddRedirector));
        actionButton.setBackground(Theme.AdaptiveRipple.filledRect(Theme.getColor(Theme.key_featuredStickers_addButton), 6));
        actionButton.setOnClickListener(e -> showEditDialog(null));
        buttonContainer.addView(actionButton, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 48, Gravity.BOTTOM | Gravity.FILL_HORIZONTAL));
        containerView.addView(buttonContainer, LayoutHelper.createFrameMarginPx(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.BOTTOM | Gravity.FILL_HORIZONTAL, backgroundPaddingLeft, 0, backgroundPaddingLeft, 0));

        adapter.update(false);
        actionBar.setTitle(getTitle());
    }

    @Override
    protected CharSequence getTitle() {
        return getString(R.string.Redirectors);
    }

    @Override
    protected RecyclerListView.SelectionAdapter createAdapter(RecyclerListView listView) {
        return adapter = new UniversalAdapter(listView, getContext(), currentAccount, getBaseFragment().getClassGuid(), true, this::fillItems, resourcesProvider);
    }

    private void fillItems(ArrayList<UItem> items, UniversalAdapter adapter) {
        items.add(UItem.asHeader(getString(R.string.BuiltIn)));
        RedirectRule builtin = UrlRedirector.builtinRule();
        UItem builtinItem = UItem.asSettingsCell(0, formatRuleText(builtin), formatRuleTarget(builtin));
        builtinItem.object = builtin;
        if (!builtin.getEnabled()) {
            builtinItem.text = grayOut(builtinItem.text);
            builtinItem.subtext = grayOut(builtinItem.subtext);
        }
        items.add(builtinItem);

        items.add(UItem.asHeader(getString(R.string.CustomRules)));
        List<RedirectRule> custom = new ArrayList<>(MomoConfig.redirectorRulesData);
        if (custom.isEmpty()) {
            UItem emptyItem = UItem.asSettingsCell(0, grayOut(getString(R.string.NoCustomRedirectorsSaved)), null);
            emptyItem.enabled = false;
            items.add(emptyItem);
        }
        for (int i = 0; i < custom.size(); i++) {
            RedirectRule rule = custom.get(i);
            UItem item = UItem.asSettingsCell(i + 1, formatRuleText(rule), formatRuleTarget(rule));
            item.object = rule;
            if (!rule.getEnabled()) {
                item.text = grayOut(item.text);
                item.subtext = grayOut(item.subtext);
            }
            items.add(item);
        }
    }

    // Gray out a disabled row using the theme's gray text color (adapts to the active theme).
    private static CharSequence grayOut(CharSequence text) {
        if (text == null || text.length() == 0) return text;
        SpannableStringBuilder ssb = new SpannableStringBuilder(text);
        ssb.setSpan(new ForegroundColorSpan(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText)), 0, ssb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return ssb;
    }

    private static String formatRuleText(RedirectRule rule) {
        return TextUtils.join(", ", rule.getFromHosts());
    }

    private static String formatRuleTarget(RedirectRule rule) {
        return "\u2192 " + rule.getToHost();
    }

    private void showEditDialog(RedirectRule existing) {
        AlertDialog.Builder builder = new AlertDialog.Builder(getContext(), resourcesProvider);
        builder.setTitle(existing == null ? getString(R.string.AddRedirector) : getString(R.string.EditRedirector));

        LinearLayout linearLayout = new LinearLayout(getContext());
        linearLayout.setOrientation(LinearLayout.VERTICAL);

        final EditTextBoldCursor fromEdit = new EditTextBoldCursor(getContext());
        fromEdit.setHintTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteHintText));
        fromEdit.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText));
        fromEdit.setHint(getString(R.string.RedirectFromHosts));
        fromEdit.setText(existing != null ? TextUtils.join(", ", existing.getFromHosts()) : "");
        fromEdit.setGravity((LocaleController.isRTL ? Gravity.RIGHT : Gravity.LEFT) | Gravity.CENTER_VERTICAL);
        linearLayout.addView(fromEdit, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 52, 8, 0, 10, 0));

        final EditTextBoldCursor toEdit = new EditTextBoldCursor(getContext());
        toEdit.setHintTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteHintText));
        toEdit.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText));
        toEdit.setHint(getString(R.string.RedirectToHost));
        toEdit.setText(existing != null ? existing.getToHost() : "");
        toEdit.setGravity((LocaleController.isRTL ? Gravity.RIGHT : Gravity.LEFT) | Gravity.CENTER_VERTICAL);
        linearLayout.addView(toEdit, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 52, 8, 0, 10, 0));

        final CheckBoxCell enabledCheck = new CheckBoxCell(getContext(), CheckBoxCell.TYPE_CHECK_BOX_DEFAULT);
        enabledCheck.setText(getString(R.string.RedirectorEnabled), null, existing == null || existing.getEnabled(), false);
        enabledCheck.setOnClickListener(v -> enabledCheck.setChecked(!enabledCheck.isChecked(), true));
        linearLayout.addView(enabledCheck, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        final CheckBoxCell openCheck = new CheckBoxCell(getContext(), CheckBoxCell.TYPE_CHECK_BOX_DEFAULT);
        openCheck.setText(getString(R.string.RedirectOnOpen), null, existing == null || existing.getOnOpen(), false);
        openCheck.setOnClickListener(v -> openCheck.setChecked(!openCheck.isChecked(), true));
        linearLayout.addView(openCheck, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        final CheckBoxCell sendTextCheck = new CheckBoxCell(getContext(), CheckBoxCell.TYPE_CHECK_BOX_DEFAULT);
        sendTextCheck.setText(getString(R.string.RedirectOnSendText), null, existing == null || existing.getOnSendText(), false);
        sendTextCheck.setOnClickListener(v -> sendTextCheck.setChecked(!sendTextCheck.isChecked(), true));
        linearLayout.addView(sendTextCheck, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        final CheckBoxCell sendEntityCheck = new CheckBoxCell(getContext(), CheckBoxCell.TYPE_CHECK_BOX_DEFAULT);
        sendEntityCheck.setText(getString(R.string.RedirectOnSendEntity), null, existing == null || existing.getOnSendEntity(), false);
        sendEntityCheck.setOnClickListener(v -> sendEntityCheck.setChecked(!sendEntityCheck.isChecked(), true));
        linearLayout.addView(sendEntityCheck, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        final CheckBoxCell copyCheck = new CheckBoxCell(getContext(), CheckBoxCell.TYPE_CHECK_BOX_DEFAULT);
        copyCheck.setText(getString(R.string.RedirectOnCopy), null, existing == null || existing.getOnCopy(), false);
        copyCheck.setOnClickListener(v -> copyCheck.setChecked(!copyCheck.isChecked(), true));
        linearLayout.addView(copyCheck, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        final CheckBoxCell forwardNoQuoteCheck = new CheckBoxCell(getContext(), CheckBoxCell.TYPE_CHECK_BOX_DEFAULT);
        forwardNoQuoteCheck.setText(getString(R.string.RedirectOnForwardNoQuote), null, existing == null || existing.getOnForwardNoQuote(), false);
        forwardNoQuoteCheck.setOnClickListener(v -> forwardNoQuoteCheck.setChecked(!forwardNoQuoteCheck.isChecked(), true));
        linearLayout.addView(forwardNoQuoteCheck, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        builder.setView(linearLayout);

        builder.setPositiveButton(getString(R.string.Save), (d, v) -> {
            ArrayList<String> hosts = new ArrayList<>();
            for (String h : fromEdit.getText().toString().split(",")) {
                String normalized = UrlRedirector.normalizeHost(h);
                if (normalized != null) hosts.add(normalized);
            }
            String toHost = UrlRedirector.normalizeHost(toEdit.getText().toString());
            if (hosts.isEmpty() || toHost == null) {
                BulletinFactory.of(getBaseFragment())
                        .createSimpleBulletin(R.raw.error, getString(R.string.InvalidRedirectorHosts))
                        .show();
                return;
            }

            ArrayList<RedirectRule> rules = new ArrayList<>(MomoConfig.redirectorRulesData);
            RedirectRule rule = new RedirectRule(
                    existing != null ? existing.getId() : UUID.randomUUID().toString(),
                    hosts,
                    toHost,
                    enabledCheck.isChecked() && openCheck.isChecked(),
                    enabledCheck.isChecked() && sendTextCheck.isChecked(),
                    enabledCheck.isChecked() && sendEntityCheck.isChecked(),
                    enabledCheck.isChecked() && copyCheck.isChecked(),
                    enabledCheck.isChecked() && forwardNoQuoteCheck.isChecked(),
                    enabledCheck.isChecked(),
                    false);
            if (existing == null) {
                rules.add(rule);
            } else {
                for (int i = 0; i < rules.size(); i++) {
                    if (rules.get(i).getId().equals(existing.getId())) {
                        rules.set(i, rule);
                        break;
                    }
                }
            }
            MomoConfig.replaceRedirectorRules(rules);
            adapter.update(false);
        });

        builder.setNegativeButton(getString(R.string.Cancel), null);

        if (existing != null) {
            builder.setNeutralButton(getString(R.string.Delete), (d, v) -> {
                ArrayList<RedirectRule> rules = new ArrayList<>(MomoConfig.redirectorRulesData);
                rules.removeIf(r -> r.getId().equals(existing.getId()));
                MomoConfig.replaceRedirectorRules(rules);
                adapter.update(false);
            });
        }

        getBaseFragment().showDialog(builder.create());
    }

    // Built-in rule: fixed hosts/target, only the modes/enabled are toggleable.
    private void showBuiltinDialog(RedirectRule builtin) {
        AlertDialog.Builder builder = new AlertDialog.Builder(getContext(), resourcesProvider);
        builder.setTitle(getString(R.string.EditBuiltinRedirector));

        LinearLayout linearLayout = new LinearLayout(getContext());
        linearLayout.setOrientation(LinearLayout.VERTICAL);

        final CheckBoxCell enabledCheck = new CheckBoxCell(getContext(), CheckBoxCell.TYPE_CHECK_BOX_DEFAULT);
        enabledCheck.setText(getString(R.string.RedirectorEnabled), null, builtin.getEnabled(), false);
        enabledCheck.setOnClickListener(v -> enabledCheck.setChecked(!enabledCheck.isChecked(), true));
        linearLayout.addView(enabledCheck, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        final CheckBoxCell openCheck = new CheckBoxCell(getContext(), CheckBoxCell.TYPE_CHECK_BOX_DEFAULT);
        openCheck.setText(getString(R.string.RedirectOnOpen), null, builtin.getOnOpen(), false);
        openCheck.setOnClickListener(v -> openCheck.setChecked(!openCheck.isChecked(), true));
        linearLayout.addView(openCheck, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        final CheckBoxCell sendTextCheck = new CheckBoxCell(getContext(), CheckBoxCell.TYPE_CHECK_BOX_DEFAULT);
        sendTextCheck.setText(getString(R.string.RedirectOnSendText), null, builtin.getOnSendText(), false);
        sendTextCheck.setOnClickListener(v -> sendTextCheck.setChecked(!sendTextCheck.isChecked(), true));
        linearLayout.addView(sendTextCheck, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        final CheckBoxCell sendEntityCheck = new CheckBoxCell(getContext(), CheckBoxCell.TYPE_CHECK_BOX_DEFAULT);
        sendEntityCheck.setText(getString(R.string.RedirectOnSendEntity), null, builtin.getOnSendEntity(), false);
        sendEntityCheck.setOnClickListener(v -> sendEntityCheck.setChecked(!sendEntityCheck.isChecked(), true));
        linearLayout.addView(sendEntityCheck, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        final CheckBoxCell copyCheck = new CheckBoxCell(getContext(), CheckBoxCell.TYPE_CHECK_BOX_DEFAULT);
        copyCheck.setText(getString(R.string.RedirectOnCopy), null, builtin.getOnCopy(), false);
        copyCheck.setOnClickListener(v -> copyCheck.setChecked(!copyCheck.isChecked(), true));
        linearLayout.addView(copyCheck, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        final CheckBoxCell forwardNoQuoteCheck = new CheckBoxCell(getContext(), CheckBoxCell.TYPE_CHECK_BOX_DEFAULT);
        forwardNoQuoteCheck.setText(getString(R.string.RedirectOnForwardNoQuote), null, builtin.getOnForwardNoQuote(), false);
        forwardNoQuoteCheck.setOnClickListener(v -> forwardNoQuoteCheck.setChecked(!forwardNoQuoteCheck.isChecked(), true));
        linearLayout.addView(forwardNoQuoteCheck, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        builder.setView(linearLayout);

        builder.setPositiveButton(getString(R.string.Save), (d, v) -> {
            MomoConfig.builtinRedirectorEnabled.setConfigBool(enabledCheck.isChecked());
            MomoConfig.builtinRedirectorOnOpen.setConfigBool(openCheck.isChecked());
            MomoConfig.builtinRedirectorOnSendText.setConfigBool(sendTextCheck.isChecked());
            MomoConfig.builtinRedirectorOnSendEntity.setConfigBool(sendEntityCheck.isChecked());
            MomoConfig.builtinRedirectorOnCopy.setConfigBool(copyCheck.isChecked());
            MomoConfig.builtinRedirectorOnForwardNoQuote.setConfigBool(forwardNoQuoteCheck.isChecked());
            adapter.update(false);
        });

        builder.setNegativeButton(getString(R.string.Cancel), null);

        getBaseFragment().showDialog(builder.create());
    }
}