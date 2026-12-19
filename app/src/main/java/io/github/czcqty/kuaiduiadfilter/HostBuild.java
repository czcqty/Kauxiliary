package io.github.czcqty.kuaiduiadfilter;

/** Names and resource IDs vary by host build, even for identical startup logic. */
enum HostBuild {
    V7112(1880, 0x7f0c008e, 0x7f090bb8, 0x7f090bb9, 0x7f090bba),
    V7130(1900, 0x7f0c0084, 0x7f090b35, 0x7f090b36, 0x7f090b37);

    static final String PACKAGE = "com.kuaiduizuoye.scan";
    private static final String ROOT = PACKAGE + ".";

    final long version;
    final int settingsLayout, back, row, toggle;
    final String coordinator, startupCheck;
    final String adSlots, campaigns, popups, feed, floating, detail, reward;
    final String settingsPage, mineFragment, menuClick, menuBuilder;

    HostBuild(long version, int settingsLayout, int back, int row, int toggle) {
        this.version = version;
        this.settingsLayout = settingsLayout;
        this.back = back;
        this.row = row;
        this.toggle = toggle;

        boolean newer = version == 1900;
        coordinator = newer ? "mf.d" : "rg.d";
        startupCheck = newer ? "hi.a" : ROOT + "activity.foreignip.a";
        adSlots = newer ? "zf.c" : "bi.a";
        campaigns = newer ? "qf.i0" : "fh.x0";
        popups = newer ? "wj.b" : "fh.y";
        feed = ROOT + (newer ? "oldmain.pages.home.feed." : "activity.main.adapter.notitlenewmain.")
                + "NoTitleNewMainRecycleviewAdapter";
        floating = ROOT + (newer ? "oldmain.components." : "activity.main.widget.")
                + "MainAdvertiseImageView";
        detail = ROOT + (newer ? "impad.components.sell." : "activity.advertisement.sell.widget.")
                + "DetailSellAdxContainerAdView";
        reward = ROOT + (newer ? "advertisement.impl.inspire." : "activity.newadvertisement.inspire.")
                + "InspireAdRequestManager";
        settingsPage = ROOT + (newer ? "settings.pages.personalrecommend." : "activity.settings.")
                + "PersonalRecommendSettingActivity";
        mineFragment = ROOT + (newer ? "mine.pages.mine." : "activity.mine.fragment.") + "MineFragment";
        menuClick = newer ? "H" : "G";
        menuBuilder = newer ? "fk.g" : ROOT + "activity.mine.util.n";
    }

    static HostBuild find(long version) {
        for (HostBuild build : values()) {
            if (build.version == version) return build;
        }
        return null;
    }
}
