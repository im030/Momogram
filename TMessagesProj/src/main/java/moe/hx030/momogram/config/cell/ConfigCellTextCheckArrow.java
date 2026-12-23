// Mixed-license file: derived in part from upstream code (GPL — see LICENSE).
// Portions copyright (c) 2026 im030 are additionally offered under the Affero
// Copyleft + NO CLAUDE License (AGPLNC-1.0, see LICENSE.AGPLNC), whose Section 14
// excludes Anthropic and its related parties from those portions.
package moe.hx030.momogram.config.cell;

import androidx.recyclerview.widget.RecyclerView;

import org.telegram.messenger.FileLog;
import org.telegram.messenger.LocaleController;
import moe.hx030.momogram.config.CellGroup;
import moe.hx030.momogram.config.ConfigItem;
import moe.hx030.momogram.ui.TextCheckArrowCell;

/**
 * Text-check row with a chevron + splitter before the toggle: [option text > | (toggle)].
 * Touching the toggle zone toggles the bound config; touching anywhere else
 * on the row invokes {@code onRowClick} (e.g. opens the redirectors manager).
 */
public class ConfigCellTextCheckArrow extends AbstractConfigCell {
    public final ConfigItem bindConfig;
    private final String title;
    private final String subtitle;
    private final Runnable onRowClick;
    private boolean enabled = true;
    public TextCheckArrowCell cell;

    public ConfigCellTextCheckArrow(ConfigItem bind, String subtitle, Runnable onRowClick) {
        this.bindConfig = bind;
        int strId = bind.getId();
        this.title = (strId != 0) ? LocaleController.getString(strId) : LocaleController.getString(bindConfig.getKey());
        this.subtitle = subtitle;
        this.onRowClick = onRowClick;
    }

    public int getType() {
        return CellGroup.ITEM_TYPE_TEXT_CHECK_ARROW;
    }

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
        if (this.cell != null)
            this.cell.setEnabled(this.enabled);
    }

    public void onBindViewHolder(RecyclerView.ViewHolder holder) {
        TextCheckArrowCell cell = (TextCheckArrowCell) holder.itemView;
        this.cell = cell;
        cell.setTextAndCheck(title, subtitle, bindConfig.Bool(), cellGroup.needSetDivider(this));
        cell.setEnabled(enabled);
    }

    public void onClick(TextCheckArrowCell cell, float x) {
        if (!enabled) return;

        if (cell.isToggleHit(x)) {
            boolean newV = bindConfig.toggleConfigBool();
            cell.setChecked(newV);

            cellGroup.runCallback(bindConfig.getKey(), newV);
        } else if (onRowClick != null) {
            try {
                onRowClick.run();
            } catch (Exception e) {
                FileLog.e("ConfigCellTextCheckArrow row click failed", e);
            }
        }
    }
}