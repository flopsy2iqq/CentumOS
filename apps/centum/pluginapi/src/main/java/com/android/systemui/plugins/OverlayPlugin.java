package com.android.systemui.plugins;

import android.view.View;

import com.android.systemui.plugins.annotations.ProvidesInterface;

@ProvidesInterface(action = OverlayPlugin.ACTION, version = OverlayPlugin.VERSION)
public interface OverlayPlugin extends Plugin {
    String ACTION = "com.android.systemui.action.PLUGIN_OVERLAY";
    int VERSION = 4;

    void setup(View statusBar, View navBar);
}
