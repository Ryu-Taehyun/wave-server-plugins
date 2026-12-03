package kr.wave.core.util;

import kr.wave.core.WaveCore;
import kr.wave.core.data.PlayerData;

import java.util.List;

/**
 * 랭크별 혜택 한 곳에서 읽기 (config.yml 의 ranks:). 랭크는 높은 쪽이 우선.
 * 값이 없는 랭크는 0 (또는 기본값)
 */
public final class RankPerks {

    /** 낮은 → 높은 */
    public static final List<String> ORDER = List.of("ace", "supreme", "exceed", "peerless", "ultimate");
    private static final long[] DEFAULT_CASH = {25_000, 50_000, 125_000, 250_000, 500_000};

    private RankPerks() {
    }

    /** 가진 랭크 중 가장 높은 것 (없으면 null) */
    public static String top(PlayerData d) {
        for (int i = ORDER.size() - 1; i >= 0; i--) if (d.ranks.contains(ORDER.get(i))) return ORDER.get(i);
        return null;
    }

    /** 그 랭크에 필요한 누적 유료 캐시 */
    public static long cash(String rank) {
        int i = ORDER.indexOf(rank);
        return WaveCore.get().getConfig().getLong("ranks.cash." + rank, i < 0 ? 0 : DEFAULT_CASH[i]);
    }

    /** ranks.<key>.<랭크> 값: 가진 가장 높은 랭크의 값 (그 랭크에 값이 없으면 한 단계씩 아래, 끝까지 없으면 def) */
    public static long of(PlayerData d, String key, long def) {
        String top = top(d);
        if (top == null) return def;
        for (int i = ORDER.indexOf(top); i >= 0; i--) {
            String path = "ranks." + key + "." + ORDER.get(i);
            if (WaveCore.get().getConfig().isSet(path)) return WaveCore.get().getConfig().getLong(path);
        }
        return def;
    }

    /** 그 랭크가 실제로 받는 값 (그 랭크에 없으면 아래 랭크 값을 이어받음) — 설명 표시용 */
    public static long at(String rank, String key, long def) {
        for (int i = ORDER.indexOf(rank); i >= 0; i--) {
            String path = "ranks." + key + "." + ORDER.get(i);
            if (WaveCore.get().getConfig().isSet(path)) return WaveCore.get().getConfig().getLong(path);
        }
        return def;
    }

    /** 그 랭크 자체의 값 (아래 랭크 값을 물려받지 않음), 없으면 0 */
    public static long exact(String rank, String key) {
        return WaveCore.get().getConfig().getLong("ranks." + key + "." + rank, 0);
    }
}
