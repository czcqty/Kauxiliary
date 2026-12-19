package io.github.czcqty.kuaiduiadfilter;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

import java.lang.reflect.Method;
import java.util.List;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;

final class ModuleSettings {
    static final String EXTRA = "io.github.czcqty.kuaiduiadfilter.module_settings";
    static final int MENU_KEY = -0x4b41;
    private static final String TITLE = "Kauxiliary 设置";

    // Group 49 is a vertical list, group 23 is the grid variant.
    // Both pass the row key to MineFragment when the host binds a click listener.
    static void addEntry(List<?> groups) throws ReflectiveOperationException {
        for (Object group : groups) {
            Class<?> pair = group.getClass();
            Method key = pair.getMethod("getKey");
            int groupKey = (int) key.invoke(group);
            if (groupKey != 49 && groupKey != 23) continue;
            Method value = pair.getMethod("getValue");
            @SuppressWarnings("unchecked")
            List<Object> rows = (List<Object>) value.invoke(group);
            int index = -1;
            for (int i = 0; i < rows.size(); i++) {
                int rowKey = (int) key.invoke(rows.get(i));
                if (rowKey == MENU_KEY) return;
                if (rowKey == 31) index = i;
            }
            if (index < 0) continue;
            Object settings = value.invoke(rows.get(index));
            Class<?> modelType = settings.getClass();
            Object model = modelType.getConstructor().newInstance();
            if (groupKey == 49) {
                Object item = modelType.getField("dxSingleItem").get(model);
                item.getClass().getField("title").set(item, TITLE);
                item.getClass().getField("subTitle").set(item, "");
            } else {
                var common = modelType.getField("mCommonItem");
                Object item = common.get(model);
                var icon = item.getClass().getField("commonItemIconId");
                icon.setInt(item, icon.getInt(common.get(settings)));
                item.getClass().getField("commonItemTitle").set(item, TITLE);
            }
            Object entry = pair.getConstructor(Object.class, Object.class).newInstance(MENU_KEY, model);
            rows.add(index + 1, entry);
            return;
        }
    }

    static void open(View item, HostBuild build) {
        item.getContext().startActivity(new Intent().setClassName(item.getContext(), build.settingsPage)
                .putExtra(EXTRA, true));
    }

    static void show(Activity activity, SharedPreferences preferences, HostBuild build) {
        LinearLayout page = template(activity, build);
        LinearLayout firstRow = takeRow(page, build);
        ViewGroup toolbar = (ViewGroup) page.getChildAt(0);
        ((TextView) toolbar.getChildAt(1)).setText(TITLE);
        page.findViewById(build.back).setOnClickListener(view -> activity.finish());
        activity.setTitle(TITLE);

        ScrollView scroll = new ScrollView(activity);
        LinearLayout rows = new LinearLayout(activity);
        rows.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(rows);
        page.addView(scroll, MATCH_PARENT, MATCH_PARENT);
        for (Filter filter : Filter.values()) {
            LinearLayout row = rows.getChildCount() == 0 ? firstRow : takeRow(template(activity, build), build);
            TextView label = (TextView) row.getChildAt(0);
            Switch toggle = row.findViewById(build.toggle);
            row.setId(View.NO_ID);
            toggle.setId(View.NO_ID);
            boolean available = filter.key != null;
            String title = available ? filter.label : filter.label + "（暂未支持）";
            label.setText(title);
            toggle.setContentDescription(title);
            toggle.setChecked(filter.enabled(preferences));
            toggle.setEnabled(available);
            row.setEnabled(available);
            if (available) {
                toggle.setOnCheckedChangeListener((button, checked) ->
                        preferences.edit().putBoolean(filter.key, checked).apply());
                row.setOnClickListener(view -> toggle.toggle());
            } else {
                row.setAlpha(0.45f);
                row.setClickable(false);
            }
            LinearLayout.LayoutParams params = (LinearLayout.LayoutParams) row.getLayoutParams();
            if (rows.getChildCount() != 0) params.topMargin = 1;
            rows.addView(row, params);
        }
        activity.setContentView(page);
    }

    private static LinearLayout template(Activity activity, HostBuild build) {
        return (LinearLayout) activity.getLayoutInflater().inflate(build.settingsLayout, null, false);
    }

    private static LinearLayout takeRow(LinearLayout template, HostBuild build) {
        LinearLayout row = template.findViewById(build.row);
        template.removeView(row);
        return row;
    }
}
