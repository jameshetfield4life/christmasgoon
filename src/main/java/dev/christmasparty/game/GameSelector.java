package dev.christmasparty.game;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

/**
 * Tekrarsiz rastgele minigame secici (Minecraft bagimliligi yok, tek basina test edilebilir).
 * Kurallar:
 *  - Ayni oyun iki round ust uste secilmez (secilebilecek baska oyun varsa).
 *  - Tum uygun oyunlar bir kez oynanmadan havuz tekrar edilmez ("torba" mantigi).
 *  - Havuzda yalnizca tek uygun oyun varsa tekrar kacinilmazdir.
 */
public final class GameSelector {
    private final Random random;
    private final Set<String> playedThisCycle = new HashSet<>();
    private String last;

    public GameSelector(Random random) {
        this.random = random;
    }

    /** @return secilen oyunun id'si; uygun oyun yoksa null */
    public String next(Collection<String> available) {
        if (available.isEmpty()) {
            return null;
        }
        List<String> candidates = new ArrayList<>();
        for (String id : available) {
            if (!playedThisCycle.contains(id)) {
                candidates.add(id);
            }
        }
        if (candidates.isEmpty()) { // dongu bitti, yeni torba
            playedThisCycle.clear();
            candidates.addAll(available);
        }
        if (candidates.size() > 1) {
            candidates.remove(last);
        } else if (candidates.get(0).equals(last) && available.size() > 1) {
            // Torbada yalnizca son oynanan kalmis: yeni donguye gec, son oyun disinda sec.
            playedThisCycle.clear();
            candidates.clear();
            for (String id : available) {
                if (!id.equals(last)) {
                    candidates.add(id);
                }
            }
        }
        String pick = candidates.get(random.nextInt(candidates.size()));
        playedThisCycle.add(pick);
        last = pick;
        return pick;
    }

    public String last() {
        return last;
    }
}
