package io.github.smartnetworkboost;

import android.app.Application;
import android.content.Intent;

import io.github.smartnetworkboost.core.StateManager;
import io.github.smartnetworkboost.data.Logger;
import io.github.smartnetworkboost.service.MonitorService;
import io.github.smartnetworkboost.service.NotificationHelper;

public final class SmartApp extends Application {
    @Override public void onCreate() {
        super.onCreate();
        NotificationHelper.ensureChannels(this);
        StateManager sm = StateManager.get(this);
        Logger.log(this, "Smart NetworkBoost 1.0.0 started, state=" + sm.state()
                + ", config_warning=" + sm.configStore.getLastLoadWarning());
        if (sm.config().smartEnabled) {
            try { startForegroundService(new Intent(this, MonitorService.class)); }
            catch (Throwable ignored) {}
        }
    }
}
