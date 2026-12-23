package io.github.smartnetworkboost.service;

import android.content.Intent;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;

import io.github.smartnetworkboost.R;
import io.github.smartnetworkboost.core.StateManager;
import io.github.smartnetworkboost.core.StateMachine.Event;
import io.github.smartnetworkboost.core.StateMachine.State;
import io.github.smartnetworkboost.data.Logger;
import io.github.smartnetworkboost.ui.MainActivity;

/** Native Quick Settings tile; state is derived from the real StateManager. */
public final class QuickBoostTile extends TileService {

    @Override public void onTileAdded() {
        super.onTileAdded();
        refresh();
    }

    @Override public void onStartListening() {
        super.onStartListening();
        refresh();
    }

    private void refresh() {
        Tile tile = getQsTile();
        if (tile == null) return;
        StateManager sm = StateManager.get(this);
        State st = sm.state();
        switch (st) {
            case OFF:
                tile.setState(Tile.STATE_INACTIVE);
                tile.setLabel("网络加速关闭");
                tile.setContentDescription("智能监测未开启");
                break;
            case SMART_STANDBY:
                tile.setState(Tile.STATE_INACTIVE);
                if (sm.isMonitorRunning()) {
                    tile.setLabel("智能待机");
                    tile.setContentDescription("监测下载流量，满足条件后提醒");
                } else {
                    tile.setState(Tile.STATE_UNAVAILABLE);
                    tile.setLabel("监测未运行");
                    tile.setContentDescription("点击恢复后台监测或手动加速");
                }
                break;
            case AUTO_PENDING:
                tile.setState(Tile.STATE_UNAVAILABLE);
                tile.setLabel("等待确认");
                tile.setContentDescription("请点击通知确认加速");
                break;
            case AUTO_TEMP:
                tile.setState(Tile.STATE_ACTIVE);
                tile.setLabel("临时加速中");
                tile.setContentDescription("下载结束后自动恢复");
                break;
            case MANUAL_PERSISTENT:
                tile.setState(Tile.STATE_ACTIVE);
                tile.setLabel("手动持续加速");
                tile.setContentDescription("需手动关闭");
                break;
            case ERROR:
                tile.setState(Tile.STATE_UNAVAILABLE);
                tile.setLabel("加速能力异常");
                tile.setContentDescription("请查看诊断日志");
                break;
            default:
                tile.setState(Tile.STATE_INACTIVE);
                tile.setLabel("Smart NetworkBoost");
        }
        tile.updateTile();
    }

    @Override public void onClick() {
        StateManager sm = StateManager.get(this);
        State st = sm.state();
        if (st == State.MANUAL_PERSISTENT) {
            sm.transition(Event.MANUAL_OFF, "tile_toggle_off", "tile");
            Logger.log(this, "tile manual off");
        } else {
            sm.transition(Event.MANUAL_ON, "tile_toggle_on", "tile");
            Logger.log(this, "tile manual on, state=" + sm.state());
        }
        startMonitorIfNeeded(sm);
        refresh();
    }

    private void startMonitorIfNeeded(StateManager sm) {
        if (sm.isMonitorRunning()) return;
        if (!sm.config().smartEnabled && !sm.isBoostActive()) return;
        try {
            Intent i = new Intent(this, MonitorService.class);
            i.setAction(MonitorService.ACTION_START);
            i.putExtra(MonitorService.EXTRA_ORIGIN, "TILE");
            startForegroundService(i);
        } catch (Throwable t) {
            Logger.log(this, "tile start monitor failed: " + t);
        }
    }

    /** Long-press is handled by SystemUI, which invokes the tile's settings intent. */
    public void onLongClick() {
        Intent i = new Intent(this, MainActivity.class);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        startActivityAndCollapse(i);
    }
}
