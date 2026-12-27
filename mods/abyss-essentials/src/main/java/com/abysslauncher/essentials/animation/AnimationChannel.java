package com.abysslauncher.essentials.animation;

import java.util.List;

/**
 * Sorted numeric keyframe track for a single bone property (position, rotation, or scale).
 */
public record AnimationChannel(List<Keyframe> keyframes) {
    public record Keyframe(float timeSec, float x, float y, float z, Easing easing) {}

    public boolean isEmpty() {
        return keyframes == null || keyframes.isEmpty();
    }

    /** Samples the track at timeSec into out[3] with zero heap allocation. */
    public void sample(float timeSec, float[] out) {
        if (isEmpty()) return;
        int count = keyframes.size();
        Keyframe first = keyframes.get(0);
        if (count == 1 || timeSec <= first.timeSec()) {
            out[0] = first.x();
            out[1] = first.y();
            out[2] = first.z();
            return;
        }
        Keyframe last = keyframes.get(count - 1);
        if (timeSec >= last.timeSec()) {
            out[0] = last.x();
            out[1] = last.y();
            out[2] = last.z();
            return;
        }
        // Linear scan is fast for typical keyframe counts (< 32); binary search fallback for larger tracks.
        int lo = 0;
        int hi = count - 1;
        while (lo + 1 < hi) {
            int mid = (lo + hi) >>> 1;
            if (keyframes.get(mid).timeSec() <= timeSec) lo = mid;
            else hi = mid;
        }
        Keyframe a = keyframes.get(lo);
        Keyframe b = keyframes.get(hi);
        float span = Math.max(1e-5f, b.timeSec() - a.timeSec());
        float t = a.easing().apply((timeSec - a.timeSec()) / span);
        out[0] = a.x() + (b.x() - a.x()) * t;
        out[1] = a.y() + (b.y() - a.y()) * t;
        out[2] = a.z() + (b.z() - a.z()) * t;
    }
}
