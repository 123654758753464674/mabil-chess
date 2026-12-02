package com.mabil.chessguide;

import java.util.ArrayList;
import java.util.List;

/**
 * 모드마다 다른 기준으로, 엔진이 뽑아준 후보 수 중에서 하나를 골라준다.
 * 후보는 점수가 높은 순서이고, 맨 앞이 가장 강한 수야.
 */
public final class ModePicker {
    public static final int NORMAL = 0, SWEEP = 1, COMEBACK = 2, PROMO = 3, SPEED = 4;

    public static final String[] NAMES = {
            "기본 (최강 수)",
            "몰살 모드 🗡️",
            "역전 쇼 모드 🎭",
            "승급 파티 👑",
            "스피드 모드 ⚡"
    };
    public static final String[] DESCS = {
            "가장 강한 수만 추천해",
            "상대 말을 전부 잡는 걸 노려",
            "처음엔 일부러 밀리다가 마지막에 확 뒤집어",
            "폰을 끝까지 보내서 퀸을 만들어",
            "제일 빨리 끝나는 수를 골라줘"
    };

    /** 후보를 몇 개까지 볼지 (기본은 1개라서 제일 강하게 찾아) */
    public static int candidateCount(int mode) {
        return mode == NORMAL ? 1 : 6;
    }

    public static final class Pick {
        public String uci;
        public String note = "";
    }

    // 역전 쇼에서 "이제 반격 시작!" 상태를 기억한다. 한 번 반격을 시작하면 판이 끝날 때까지 이어가.
    private boolean fighting = false;
    private int lastOwn = 99;

    private static int val(int piece) {
        switch (Math.abs(piece)) {
            case Chess.P: return 1;
            case Chess.N: return 3;
            case Chess.B: return 3;
            case Chess.R: return 5;
            case Chess.Q: return 9;
            default: return 0;
        }
    }

    private static boolean isCapture(Chess pos, int m) {
        if (pos.b[Chess.to(m)] != 0) return true;
        return Math.abs(pos.b[Chess.from(m)]) == Chess.P && Chess.to(m) == pos.ep && pos.ep >= 0;
    }

    private static int victim(Chess pos, int m) {
        int t = pos.b[Chess.to(m)];
        return t != 0 ? val(t) : 1;   // 앙파상은 폰
    }

    private static boolean givesCheck(Chess pos, int m) {
        Chess q = pos.play(m);
        return q.inCheck(q.side);
    }

    /** 지금 둘 차례인 쪽(side)의 킹 아닌 말 개수 */
    private static int count(Chess pos, int color) {
        int n = 0;
        for (int i = 0; i < 64; i++) {
            int p = pos.b[i];
            if (p != 0 && Math.abs(p) != Chess.K && (p > 0) == (color > 0)) n++;
        }
        return n;
    }

    /** m을 두고 나면 상대가 바로 얻을 수 있는 말 점수 (되잡을 수 있으면 그만큼 뺀다) */
    private static int hangLoss(Chess pos, int m) {
        Chess q = pos.play(m);
        int worst = 0;
        for (int c : q.legalMoves()) {
            if (!isCapture(q, c)) continue;
            int gain = victim(q, c);
            Chess qq = q.play(c);
            int capturer = val(q.b[Chess.from(c)]);
            for (int re : qq.legalMoves()) {
                if (Chess.to(re) == Chess.to(c)) { gain -= capturer; break; }
            }
            if (gain > worst) worst = gain;
        }
        return worst;
    }

    private static final class Item {
        final Engine.Cand cand;
        final int move;
        Item(Engine.Cand c, int m) { cand = c; move = m; }
        int eval() { return cand.eval(); }
    }

    public Pick pick(int mode, Chess pos, List<Engine.Cand> cands, int comebackLeft, int comebackLimit) {
        List<Item> items = new ArrayList<Item>();
        for (Engine.Cand c : cands) {
            int m = pos.parseUci(c.uci);
            if (m >= 0) items.add(new Item(c, m));
        }
        Pick out = new Pick();
        if (items.isEmpty()) return out;
        Item best = items.get(0);
        out.uci = best.cand.uci;
        if (mode == NORMAL || items.size() == 1) {
            if (mode == COMEBACK) updateFighting(pos, comebackLeft, true);
            return out;
        }

        int bestEval = best.eval();
        switch (mode) {
            case SWEEP: return sweep(pos, items, bestEval, out);
            case COMEBACK: return comeback(pos, items, bestEval, comebackLeft, comebackLimit, out);
            case PROMO: return promo(pos, items, bestEval, out);
            case SPEED: return speed(pos, items, bestEval, out);
            default: return out;
        }
    }

    /** 점수가 너무 떨어지지 않는 후보만 안전하다고 본다 (이기고 있으면 조금 더 여유를 줘) */
    private static boolean safe(Item it, int bestEval, int tol) {
        return it.eval() >= Math.min(bestEval - tol, 250);
    }

    private Pick sweep(Chess pos, List<Item> items, int bestEval, Pick out) {
        int oppLeft = count(pos, -pos.side);
        Item chosen = null;
        double chosenScore = -1e9;
        for (Item it : items) {
            if (!safe(it, bestEval, 150)) continue;
            // 상대 말이 아직 3개 이상이면 일찍 끝내는 체크메이트는 미룬다 (다 잡는 게 목표니까)
            if (it.cand.mate > 0 && oppLeft > 2 && items.size() > 1) continue;
            double score = it.eval() / 100.0;
            if (isCapture(pos, it.move)) score += 1000 + victim(pos, it.move) * 10;
            if (givesCheck(pos, it.move)) score += 5;
            if (score > chosenScore) { chosenScore = score; chosen = it; }
        }
        if (chosen == null) chosen = items.get(0);
        out.uci = chosen.cand.uci;
        out.note = "🗡️ 몰살 모드: 상대 말 " + oppLeft + "개 남았어";
        return out;
    }

    private void updateFighting(Chess pos, int left, boolean bestOnly) {
        int own = count(pos, pos.side);
        if (own > lastOwn || pos.full <= 1) fighting = false;   // 새 판이 시작됐어
        lastOwn = own;
        if (own <= left) fighting = true;
    }

    private Pick comeback(Chess pos, List<Item> items, int bestEval, int left, int limit, Pick out) {
        updateFighting(pos, left, false);
        int own = count(pos, pos.side);
        if (!fighting && bestEval < -limit) fighting = true;   // 이미 너무 밀렸으면 이제 반격!
        if (fighting) {
            out.note = "🔥 반격 시작! 최강 수로 뒤집어";
            return out;   // out.uci는 이미 가장 강한 수
        }
        Item chosen = null;
        int chosenLoss = 0;
        for (Item it : items) {
            if (it.eval() < -limit || it.cand.mate < 0) continue;   // 위험 한계를 넘는 수는 안 써
            int loss = hangLoss(pos, it.move);
            if (loss > chosenLoss || (loss == chosenLoss && chosen != null && it.eval() > chosen.eval())) {
                chosenLoss = loss;
                chosen = it;
            }
        }
        if (chosen != null && chosenLoss > 0) out.uci = chosen.cand.uci;
        out.note = "🎭 밀리는 연기 중! 남은 말 " + own + "개 → " + left + "개 되면 반격";
        return out;
    }

    private Pick promo(Chess pos, List<Item> items, int bestEval, Pick out) {
        Item chosen = null;
        double chosenScore = -1e9;
        for (Item it : items) {
            if (!safe(it, bestEval, 250)) continue;
            int m = it.move;
            double score = it.eval() / 100.0;
            if (Chess.promo(m) == Chess.Q) score += 5000;
            else if (Math.abs(pos.b[Chess.from(m)]) == Chess.P) {
                int rank = pos.side > 0 ? (Chess.to(m) >> 3) : 7 - (Chess.to(m) >> 3);
                score += 100 + rank * 40;
            }
            if (score > chosenScore) { chosenScore = score; chosen = it; }
        }
        if (chosen == null) chosen = items.get(0);
        out.uci = chosen.cand.uci;
        out.note = "👑 승급 파티: 폰을 끝까지 보내자";
        return out;
    }

    private Pick speed(Chess pos, List<Item> items, int bestEval, Pick out) {
        Item mateItem = null;
        for (Item it : items) {
            if (it.cand.mate > 0 && (mateItem == null || it.cand.mate < mateItem.cand.mate)) mateItem = it;
        }
        if (mateItem != null) {
            out.uci = mateItem.cand.uci;
            out.note = "⚡ " + mateItem.cand.mate + "수 안에 체크메이트!";
            return out;
        }
        if (bestEval >= 300) {
            // 이기고 있으면 말을 바꿔서(교환) 판을 빨리 단순하게 만든다
            Item chosen = null;
            double chosenScore = -1e9;
            for (Item it : items) {
                if (!safe(it, bestEval, 100)) continue;
                double score = it.eval() / 50.0;
                if (isCapture(pos, it.move)) score += victim(pos, it.move) * 10;
                if (givesCheck(pos, it.move)) score += 30;
                if (score > chosenScore) { chosenScore = score; chosen = it; }
            }
            if (chosen != null) out.uci = chosen.cand.uci;
            out.note = "⚡ 스피드 모드: 빨리 끝내자";
        } else {
            out.note = "⚡ 스피드 모드: 아직은 최강 수로 가자";
        }
        return out;
    }
}
