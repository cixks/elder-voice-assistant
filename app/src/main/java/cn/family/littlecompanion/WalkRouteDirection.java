package cn.family.littlecompanion;

import android.location.Location;
import com.amap.api.navi.model.AMapNaviLink;
import com.amap.api.navi.model.AMapNaviLocation;
import com.amap.api.navi.model.AMapNaviPath;
import com.amap.api.navi.model.AMapNaviStep;
import com.amap.api.navi.model.NaviLatLng;
import java.util.List;
import java.util.ArrayList;

/** Uses matched walking-route geometry, never the direct bearing to the destination. */
final class WalkRouteDirection {
    final float bearing;
    final int meters;

    private WalkRouteDirection(float bearing, double meters) {
        this.bearing = bearing;
        this.meters = Math.max(0, (int) Math.round(meters));
    }

    /** Walking SDKs may omit match flags/indices: match geometry conservatively instead. */
    static final class Tracker {
        private final List<NaviLatLng> points = new ArrayList<>();
        private final List<Integer> ends = new ArrayList<>();
        private final List<Double> cumulative = new ArrayList<>();
        private int previous = -1;

        void reset(AMapNaviPath path) {
            points.clear(); ends.clear(); cumulative.clear(); previous = -1;
            if (path == null || path.getSteps() == null) return;
            for (AMapNaviStep step : path.getSteps()) {
                List<NaviLatLng> coords = step.getCoords();
                if (coords == null) continue;
                for (NaviLatLng p : coords) {
                    if (!valid(p)) { points.clear(); ends.clear(); return; }
                    if (points.isEmpty() || distance(points.get(points.size() - 1), p) > 0.5) points.add(p);
                }
                if (!points.isEmpty()) ends.add(points.size() - 1);
            }
            double total = 0;
            for (int i = 0; i < points.size(); i++) {
                if (i > 0) total += distance(points.get(i - 1), points.get(i));
                cumulative.add(total);
            }
        }

        WalkRouteDirection calculate(AMapNaviLocation location) {
            if (location == null || !valid(location.getCoord()) || points.size() < 2) return null;
            NaviLatLng position = location.getCoord();
            int best = -1;
            double nearest = Double.MAX_VALUE, second = Double.MAX_VALUE;
            NaviLatLng projected = null;
            double scale = Math.cos(Math.toRadians(position.getLatitude()));
            // Continuity limits prevent jumping to a distant loop in the route.
            int first = previous < 0 ? 0 : Math.max(0, previous - 3);
            int last = points.size() - 1;
            if (previous >= 0) {
                last = previous + 1;
                while (last < points.size() - 1 && cumulative.get(last) - cumulative.get(previous) < 100) last++;
            }
            double[] errors = new double[last - first];
            java.util.Arrays.fill(errors, Double.MAX_VALUE);
            for (int i = first; i < last; i++) {
                NaviLatLng a = points.get(i), b = points.get(i + 1);
                double dx = (b.getLongitude() - a.getLongitude()) * scale, dy = b.getLatitude() - a.getLatitude();
                double denominator = dx * dx + dy * dy;
                if (denominator < 1e-16) continue;
                double t = ((position.getLongitude() - a.getLongitude()) * scale * dx
                        + (position.getLatitude() - a.getLatitude()) * dy) / denominator;
                t = Math.max(0, Math.min(1, t));
                NaviLatLng p = new NaviLatLng(a.getLatitude() + t * dy,
                        a.getLongitude() + t * (b.getLongitude() - a.getLongitude()));
                double error = distance(position, p);
                errors[i - first] = error;
                if (error < nearest) {
                    nearest = error; best = i; projected = p;
                }
            }
            if (best >= 0) {
                for (int i = first; i < last; i++) {
                    // Dense points along the same straight road are not ambiguous alternatives.
                    boolean distant = Math.abs(cumulative.get(i) - cumulative.get(best)) > 50;
                    boolean differentDirection = Math.abs(delta(bearing(points.get(i), points.get(i + 1))
                            - bearing(points.get(best), points.get(best + 1)))) > 45;
                    if (Math.abs(i - best) > 1 && (distant || differentDirection)) {
                        second = Math.min(second, errors[i - first]);
                    }
                }
            }
            if (best < 0 || nearest > 30 || second - nearest < 8) return null;
            previous = best;
            float heading = bearing(points.get(best), points.get(best + 1));
            double remaining = distance(projected, points.get(best + 1));
            int end = points.size() - 1;
            for (int boundary : ends) { if (boundary > best) { end = boundary; break; } }
            for (int i = best + 1; i < end; i++) {
                if (Math.abs(delta(bearing(points.get(i), points.get(i + 1)) - heading)) > 30) break;
                remaining += distance(points.get(i), points.get(i + 1));
            }
            return new WalkRouteDirection(heading, remaining);
        }
    }

    static WalkRouteDirection calculate(AMapNaviPath path, AMapNaviLocation location) {
        if (path == null || location == null || !location.isMatchNaviPath()) return null;
        List<AMapNaviStep> steps = path.getSteps();
        int stepIndex = location.getCurStepIndex();
        if (steps == null || stepIndex < 0 || stepIndex >= steps.size()) return null;
        List<AMapNaviLink> links = steps.get(stepIndex).getLinks();
        int linkIndex = location.getCurLinkIndex(), pointIndex = location.getCurPointIndex();
        if (links == null || linkIndex < 0 || linkIndex >= links.size()) return null;
        NaviLatLng position = location.getCoord();
        if (!valid(position)) return null;
        List<NaviLatLng> points = links.get(linkIndex).getCoords();
        if (points == null || pointIndex < 0 || pointIndex >= points.size() - 1) return null;
        NaviLatLng start = points.get(pointIndex), end = points.get(pointIndex + 1);
        if (!valid(start) || !valid(end)) return null;
        // Project onto the SDK-matched segment; reject implausible index/location combinations.
        double scale = Math.cos(Math.toRadians(position.getLatitude()));
        double dx = (end.getLongitude() - start.getLongitude()) * scale;
        double dy = end.getLatitude() - start.getLatitude();
        double denominator = dx * dx + dy * dy;
        if (denominator < 1e-16) return null;
        double t = ((position.getLongitude() - start.getLongitude()) * scale * dx
                + (position.getLatitude() - start.getLatitude()) * dy) / denominator;
        t = Math.max(0, Math.min(1, t));
        NaviLatLng projected = new NaviLatLng(start.getLatitude() + t * dy,
                start.getLongitude() + t * (end.getLongitude() - start.getLongitude()));
        if (distance(position, projected) > 35) return null;
        float heading = bearing(start, end);
        double remaining = distance(projected, end);
        // Distance is along the route until a significant bend or this navigation step ends.
        NaviLatLng previous = end;
        for (int l = linkIndex; l < links.size(); l++) {
            List<NaviLatLng> coords = links.get(l).getCoords();
            if (coords == null) return null;
            int first = l == linkIndex ? pointIndex + 2 : 0;
            for (int p = first; p < coords.size(); p++) {
                NaviLatLng next = coords.get(p);
                if (!valid(next)) return null;
                double length = distance(previous, next);
                if (length < 0.5) { previous = next; continue; }
                if (Math.abs(delta(bearing(previous, next) - heading)) > 30) {
                    return new WalkRouteDirection(heading, remaining);
                }
                remaining += length;
                previous = next;
            }
        }
        return new WalkRouteDirection(heading, remaining);
    }

    static float delta(float angle) { return ((angle % 360) + 540) % 360 - 180; }

    String compassLabel() {
        String[] names = {"北", "东北", "东", "东南", "南", "西南", "西", "西北"};
        int index = Math.round(((bearing % 360 + 360) % 360) / 45f) % 8;
        return names[index];
    }

    private static boolean valid(NaviLatLng p) {
        return p != null && Double.isFinite(p.getLatitude()) && Double.isFinite(p.getLongitude())
                && Math.abs(p.getLatitude()) <= 90 && Math.abs(p.getLongitude()) <= 180;
    }

    private static double distance(NaviLatLng a, NaviLatLng b) {
        float[] result = new float[1];
        Location.distanceBetween(a.getLatitude(), a.getLongitude(), b.getLatitude(), b.getLongitude(), result);
        return result[0];
    }

    private static float bearing(NaviLatLng a, NaviLatLng b) {
        float[] result = new float[2];
        Location.distanceBetween(a.getLatitude(), a.getLongitude(), b.getLatitude(), b.getLongitude(), result);
        return result[1];
    }
}
