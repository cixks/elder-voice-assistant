package cn.family.littlecompanion;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.widget.LinearLayout;
import android.widget.Toast;
import android.widget.EditText;
import android.widget.ScrollView;
import java.util.List;

/** The everyday home screen deliberately contains no editable configuration. */
public final class MainActivity extends Activity {
    private LinearLayout placesPanel;
    private int searchTicket;
    @Override public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        LinearLayout page = Ui.column(this);
        page.setBackgroundColor(Color.rgb(242, 247, 245));
        page.addView(Ui.text(this, "小伴", 34));
        page.addView(Ui.text(this, "打开悬浮窗后，点悬浮球，再用麦克风说话。", 19));
        page.addView(Ui.button(this, "打开悬浮窗", v -> openOverlay()));
        page.addView(Ui.button(this, "关闭悬浮窗", v -> {
            stopService(new Intent(this, OverlayService.class));
            stopService(new Intent(this, ScreenCaptureService.class)); toast("悬浮窗和屏幕共享已关闭");
        }));
        page.addView(Ui.button(this, "设置", v -> startActivity(new Intent(this, SettingsActivity.class))));
        page.addView(Ui.text(this, "常用地点", 25));
        page.addView(Ui.button(this, "＋ 保存地点", v -> addPlace()));
        placesPanel = new LinearLayout(this);
        placesPanel.setOrientation(LinearLayout.VERTICAL);
        page.addView(placesPanel);
        refreshPlaces();
        ScrollView scroll = new ScrollView(this); scroll.addView(page);
        setContentView(scroll);
    }

    private void refreshPlaces() {
        placesPanel.removeAllViews();
        List<SavedPlaces.Place> places = SavedPlaces.all(this);
        if (places.isEmpty()) placesPanel.addView(Ui.text(this, "保存后，可以直接说：去老市场。", 17));
        for (SavedPlaces.Place place : places) {
            placesPanel.addView(Ui.button(this, "📍 " + place.name, v -> new AlertDialog.Builder(this)
                    .setTitle(place.name).setMessage(place.title + "\n" + place.address)
                    .setPositiveButton("重命名", (d, w) -> namePlace(place, place))
                    .setNeutralButton("删除", (d, w) -> new AlertDialog.Builder(this).setMessage("删除“" + place.name + "”？")
                            .setPositiveButton("删除", (dd, ww) -> {
                                List<SavedPlaces.Place> items = SavedPlaces.all(this);
                                items.removeIf(p -> p.name.equals(place.name));
                                toast(SavedPlaces.save(this, items) ? "已删除" : "保存失败"); refreshPlaces();
                            }).setNegativeButton("取消", null).show())
                    .setNegativeButton("关闭", null).show()));
        }
    }

    private void addPlace() {
        Settings settings = new Settings(this);
        if (!AmapNavigator.configured(settings) || !AmapNavigator.privacyAgreed(settings)) {
            toast("请先在设置中配置高德并同意定位与搜索隐私说明"); return;
        }
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION}, 2); return;
        }
        EditText query = new EditText(this); query.setHint("输入地点名称或地址");
        new AlertDialog.Builder(this).setTitle("查找要保存的地点").setView(query)
                .setPositiveButton("查找", (d, w) -> {
                    String text = query.getText().toString().trim();
                    if (text.isEmpty()) { toast("请填写地点"); return; }
                    int ticket = ++searchTicket;
                    toast("正在查找附近地点");
                    AmapNavigator.searchDestination(this, settings, text, new AmapNavigator.SearchCallback() {
                        @Override public void onSuccess(AmapNavigator.SearchResult result) {
                            if (isFinishing() || isDestroyed() || ticket != searchTicket) return;
                            if (result.candidates.isEmpty()) { toast("没有找到，请换个名称"); return; }
                            String[] labels = new String[result.candidates.size()];
                            for (int i = 0; i < labels.length; i++) {
                                AmapNavigator.Candidate c = result.candidates.get(i);
                                labels[i] = c.title + "\n" + c.address + "\n直线约" + AmapNavigator.formatDistance(c.distanceMeters);
                            }
                            new AlertDialog.Builder(MainActivity.this).setTitle("请核对实际地点")
                                    .setItems(labels, (dd, index) -> {
                                        AmapNavigator.Candidate c = result.candidates.get(index);
                                        namePlace(new SavedPlaces.Place("", c.title, c.address, c.lat, c.lng), null);
                                    }).setNegativeButton("取消", null).show();
                        }
                        @Override public void onError(String message) {
                            if (!isFinishing() && !isDestroyed() && ticket == searchTicket) toast(message);
                        }
                    });
                }).setNegativeButton("取消", null).show();
    }

    private void namePlace(SavedPlaces.Place place, SavedPlaces.Place old) {
        EditText name = new EditText(this); name.setSingleLine(true);
        name.setHint("例如：老市场、女儿家"); name.setText(old == null ? "" : old.name);
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("给地点起个好记的名字")
                .setMessage(place.title + "\n" + place.address).setView(name)
                .setPositiveButton("保存", null).setNegativeButton("取消", null).create();
        dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String alias = name.getText().toString().trim();
            if (alias.isEmpty() || alias.length() > 24) { name.setError("请填写1到24字的名字"); return; }
            List<SavedPlaces.Place> places = SavedPlaces.all(this);
            for (SavedPlaces.Place p : places) {
                if (p.name.equals(alias) && (old == null || !p.name.equals(old.name))) {
                    name.setError("名字已存在，请换一个"); return;
                }
            }
            if (old != null) places.removeIf(p -> p.name.equals(old.name));
            places.add(new SavedPlaces.Place(alias, place.title, place.address, place.lat, place.lng));
            if (!SavedPlaces.save(this, places)) { toast("保存失败，请重试"); return; }
            dialog.dismiss(); refreshPlaces(); toast("已保存，以后可以说：去" + alias);
        }));
        dialog.show();
    }

    private void openOverlay() {
        if (!new Settings(this).configured()) { toast("请先让家人在设置中配置对话接口"); return; }
        if (!android.provider.Settings.canDrawOverlays(this)) {
            new AlertDialog.Builder(this).setMessage("请允许显示在其他应用上层，然后返回再次打开悬浮窗。")
                    .setPositiveButton("去设置", (dialog, which) -> startActivity(new Intent(
                            android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName()))))
                    .setNegativeButton("取消", null).show(); return;
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, 1); return;
        }
        startForegroundService(new Intent(this, OverlayService.class)); toast("悬浮窗已打开");
    }
    @Override public void onRequestPermissionsResult(int request, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(request, permissions, results);
        if (request == 2) {
            if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) addPlace();
            else toast("需要精确定位权限才能查找附近地点");
            return;
        }
        if (request == 1 && results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED) openOverlay();
        else toast("需要麦克风权限才能录音");
    }
    private void toast(String message) { Toast.makeText(this, message, Toast.LENGTH_LONG).show(); }
}
