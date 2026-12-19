package io.github.czcqty.kuaiduiadfilter;

import android.content.SharedPreferences;

enum Filter {
    SPLASH("过滤开屏广告", "filter_splash"),
    REWARD("过滤激励视频", "filter_reward_video"),
    FEED("过滤首页信息流广告", "filter_home_feed"),
    FLOATING("过滤首页悬浮广告", "filter_home_floating"),
    PROFILE("过滤「我的」横幅和悬浮广告", "filter_profile"),
    POPUPS("过滤广告弹窗", "filter_popups"),
    DETAIL("过滤答案详情广告", "filter_answer_detail"),
    SEARCH("过滤搜索和图片浏览广告", "filter_search"),
    MEMBERSHIP("屏蔽会员推广", null);

    final String label;
    final String key;

    Filter(String label, String key) {
        this.label = label;
        this.key = key;
    }

    boolean enabled(SharedPreferences preferences) {
        return key != null && preferences.getBoolean(key, true);
    }

    static Filter forSlot(int slot) {
        return switch (slot) {
            case 20, 501 -> SPLASH;
            case 1, 6, 14, 15, 16, 17 -> FEED;
            case 7 -> POPUPS;
            case 505 -> DETAIL;
            case 3, 5, 10, 19, 24, 26, 510 -> SEARCH;
            default -> null;
        };
    }
}
