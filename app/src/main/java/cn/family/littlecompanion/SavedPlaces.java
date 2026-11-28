package cn.family.littlecompanion;

import android.content.Context;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.List;

/** Private, device-local named coordinates. Names are exact aliases, not fuzzy POI queries. */
final class SavedPlaces {
    static final class Place {
        final String name, title, address;
        final double lat, lng;
        Place(String name, String title, String address, double lat, double lng) {
            this.name = name; this.title = title; this.address = address; this.lat = lat; this.lng = lng;
        }
        AmapNavigator.Candidate candidate() {
            return new AmapNavigator.Candidate(name, address, "", "", lat, lng, -1);
        }
    }
    static List<Place> all(Context context) {
        List<Place> result = new ArrayList<>();
        try {
            JSONArray array = new JSONArray(context.getSharedPreferences("saved_places", 0).getString("items", "[]"));
            for (int i = 0; i < array.length(); i++) {
                JSONObject p = array.getJSONObject(i);
                double lat = p.getDouble("lat"), lng = p.getDouble("lng");
                if (!Double.isFinite(lat) || !Double.isFinite(lng) || Math.abs(lat) > 90 || Math.abs(lng) > 180) continue;
                result.add(new Place(p.getString("name"), p.getString("title"), p.optString("address"), lat, lng));
            }
        } catch (Exception ignored) { }
        return result;
    }
    static Place find(Context context, String name) {
        for (Place p : all(context)) if (p.name.equals(name.trim())) return p;
        return null;
    }
    static boolean save(Context context, List<Place> places) {
        try {
            JSONArray array = new JSONArray();
            for (Place p : places) array.put(new JSONObject().put("name", p.name).put("title", p.title)
                    .put("address", p.address).put("lat", p.lat).put("lng", p.lng));
            return context.getSharedPreferences("saved_places", 0).edit().putString("items", array.toString()).commit();
        } catch (Exception ignored) { return false; }
    }
}
