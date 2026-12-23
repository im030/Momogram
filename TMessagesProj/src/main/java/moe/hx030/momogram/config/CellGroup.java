// Mixed-license file: derived in part from upstream code (GPL — see LICENSE).
// Portions copyright (c) 2026 im030 are additionally offered under the Affero
// Copyleft + NO CLAUDE License (AGPLNC-1.0, see LICENSE.AGPLNC), whose Section 14
// excludes Anthropic and its related parties from those portions.
package moe.hx030.momogram.config;

import android.view.View;
import android.view.ViewGroup;

import androidx.recyclerview.widget.RecyclerView;

import org.telegram.messenger.FileLog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.Components.RecyclerListView;

import java.util.ArrayList;

import moe.hx030.momogram.config.cell.AbstractConfigCell;
import moe.hx030.momogram.config.cell.ConfigCellDivider;

public class CellGroup {
    public static final int ITEM_TYPE_DIVIDER = 1;
    public static final int ITEM_TYPE_TEXT_SETTINGS_CELL = 2;
    public static final int ITEM_TYPE_TEXT_CHECK = 3;
    public static final int ITEM_TYPE_HEADER = 4;
    public static final int ITEM_TYPE_TEXT_DETAIL = 5;
    public static final int ITEM_TYPE_TEXT = 6;
    public static final int ITEM_TYPE_TEXT_CHECK_ARROW = 7;

    public BaseFragment thisFragment;
    public RecyclerListView listView;
    public RecyclerListView.SelectionAdapter listAdapter;
    public ArrayList<AbstractConfigCell> rows;

    public CallBackSettingsChanged callBackSettingsChanged;

    public CellGroup(BaseFragment thisFragment) {
        this.thisFragment = thisFragment;
        this.rows = new ArrayList<>();
    }

    public void setListAdapter(RecyclerListView lv, RecyclerListView.SelectionAdapter la) {
        this.listView = lv;
        this.listAdapter = la;
    }

    public AbstractConfigCell appendCell(AbstractConfigCell cell) {
        cell.bindCellGroup(this);
        this.rows.add(cell);
        return cell;
    }

    public AbstractConfigCell appendCell(AbstractConfigCell cell, boolean display) {
        cell.bindCellGroup(this);
        if (display) // For censored features, don't show it forever.
            this.rows.add(cell);
        return cell;
    }

    public interface CallBackSettingsChanged {
        void run(String key, Object newValue);
    }

    public void runCallback(String key, Object newValue) {
        if (callBackSettingsChanged == null) return;
        try {
            callBackSettingsChanged.run(key, newValue);
        } catch (Exception e) {
            FileLog.e("CellGroup settings callback failed for key: " + key, e);
        }
    }

    public interface OnBindViewHolder {
        void onBindViewHolder(RecyclerView.ViewHolder holder);
    }

    //Utils
    public static void hideItemFromRecyclerView(View cell, boolean hide) {
        if (cell == null) return;
        if (cell != null) return; //TODO hideItemFromRecyclerView
        ViewGroup.LayoutParams params = cell.getLayoutParams();
        if (hide) {
            cell.setVisibility(View.GONE);
            params.height = 0;
        } else {
            cell.setVisibility(View.VISIBLE);
            params.height = ViewGroup.LayoutParams.WRAP_CONTENT;
        }
        cell.setLayoutParams(params);
    }

    public boolean needSetDivider(AbstractConfigCell cell) {
        return !(rows.get(rows.indexOf(cell) + 1) instanceof ConfigCellDivider);
    }

}