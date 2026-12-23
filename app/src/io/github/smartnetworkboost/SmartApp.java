package io.github.smartnetworkboost;

import android.app.Application;

import io.github.smartnetworkboost.core.StateManager;
import io.github.smartnetworkboost.data.Logger;
import io.github.smartnetworkboost.service.NotificationHelper;

public final class SmartApp extends Application {
    @Override public void onCreate() {
        super.onCreate();
        NotificationHelper.ensureChannels(this);
        StateManager sm = StateManager.get(this);
        Logger.log(this, "Smart NetworkBoost 1.0.1 initialized, state=" + sm.state()
                + ", config_warning=" + sm.configStore.getLastLoadWarning());
        // No foreground service is started from Application.onCreate: on Android 15+
        // silent FGS starts are illegal and monitoring must be explicitly resumed by the user.
    }
}
