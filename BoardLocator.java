package com.mabil.chessguide;

import java.util.ArrayList;
import java.util.List;

/**
 * 화면 어디에 체스판이 있는지 스스로 찾는다.
 * (듀오링고 체스는 화면 모양이 여러 가지라서, 좌표를 미리 정해두면 안 맞을 때가 있어)
 *
 * 방법: 빈 줄을 가로로 훑으면 칸 경계가 같은 간격으로 7개 나타나고,
 *       칸 모서리를 세로로 훑으면 줄 경계가 같은 간격으로 7개 나타나.
 */
public final class BoardLocator {

    public static final class Geo {
        public final double left, top, size;

        public Geo(double left, double top, double size) {
            this.left = left;
            this.top = top;
            this.size = size;
        }
    }

    private static final int DIFF = 12;          // 이 정도 색이 달라지면 "경계"
    private static final double MIN_SIZE_FRAC = 0.105; // 한 칸 크기 / 화면 너비 범위
    private static final double MAX_SIZE_FRAC = 0.135;

    private static int dist(int a, int b) {
        return Math.abs(((a >> 16) & 255) - ((b >> 16) & 255))
                + Math.abs(((a >> 8) & 255) - ((b >> 8) & 255))
                + Math.abs((a & 255) - (b & 255));
    }

    /** 경계가 비슷한 간격으로 7개 이상 이어지는 가장 긴 부분을 찾는다. 없으면 null */
    private static List<Double> findRun(List<Integer> b, double minD, double maxD) {
        List<Double> best = null;
        int n = b.size();
        for (int i = 0; i < n; i++) {
            for (int j = i + 1; j < n; j++) {
                double d0 = b.get(j) - b.get(i);
                if (d0 < minD || d0 > maxD) continue;
                List<Double> run = new ArrayList<>();
                run.add((double) b.get(i));
                run.add((double) b.get(j));
                double last = b.get(j);
                int idx = j;
                while (true) {
                    int next = -1;
                    for (int k = idx + 1; k < n; k++) {
                        double dd = b.get(k) - last;
                        if (Math.abs(dd - d0) <= 2.5) { next = k; break; }
                        if (dd > d0 + 3) break;
                    }
                    if (next < 0) break;
                    last = b.get(next);
                    idx = next;
                    run.add(last);
                }
                if (run.size() >= 7 && (best == null || run.size() > best.size())) best = run;
            }
        }
        return best;
    }

    private static double runStep(List<Double> run) {
        return (run.get(run.size() - 1) - run.get(0)) / (run.size() - 1);
    }

    /** 이 위치가 진짜 체스판이면 칸 모서리 색이 바둑판처럼 번갈아 나와. 맞는 칸 수(최대 64)를 돌려준다 */
    private static int checkerScore(BoardReader.Pixels p, double left, double top, double size) {
        int[] col = new int[64];
        for (int r = 0; r < 8; r++) {
            for (int c = 0; c < 8; c++) {
                col[r * 8 + c] = p.rgb((int) (left + (c + 0.12) * size), (int) (top + (r + 0.12) * size));
            }
        }
        int[] mean = new int[2];
        for (int par = 0; par < 2; par++) {
            long sr = 0, sg = 0, sb = 0;
            int n = 0;
            for (int r = 0; r < 8; r++) {
                for (int c = 0; c < 8; c++) {
                    if ((r + c) % 2 != par) continue;
                    sr += (col[r * 8 + c] >> 16) & 255;
                    sg += (col[r * 8 + c] >> 8) & 255;
                    sb += col[r * 8 + c] & 255;
                    n++;
                }
            }
            mean[par] = (int) (sr / n) << 16 | (int) (sg / n) << 8 | (int) (sb / n);
        }
        if (dist(mean[0], mean[1]) < 8) return 0;
        int ok = 0;
        for (int r = 0; r < 8; r++) {
            for (int c = 0; c < 8; c++) {
                if (dist(col[r * 8 + c], mean[(r + c) % 2]) <= 14) ok++;
            }
        }
        return ok;
    }

    /** 같은 위치에서 두 번 이상 나온 후보만 믿기 위한 도우미 */
    private static final class Cand {
        double first, d;
        int votes, n;
    }

    public static Geo locate(BoardReader.Pixels p, int w, int h) {
        double minD = w * MIN_SIZE_FRAC, maxD = w * MAX_SIZE_FRAC;

        // 1) 가로로 훑어서 칸 경계(왼쪽 위치, 칸 크기) 찾기
        List<Cand> cands = new ArrayList<>();
        for (int y = (int) (h * 0.15); y < (int) (h * 0.85); y += 5) {
            List<Integer> bounds = new ArrayList<>();
            int prev = p.rgb(0, y);
            int lastB = -100;
            for (int x = 1; x < w; x++) {
                int c = p.rgb(x, y);
                if (dist(c, prev) > DIFF) {
                    if (x - lastB > 3) {
                        bounds.add(x);
                        lastB = x;
                    }
                }
                prev = c;
            }
            List<Double> run = findRun(bounds, minD, maxD);
            if (run == null) continue;
            double d = runStep(run);
            boolean merged = false;
            for (Cand c : cands) {
                if (Math.abs(c.first - run.get(0)) <= 3 && Math.abs(c.d - d) <= 2 && c.n == run.size()) {
                    c.votes++;
                    merged = true;
                    break;
                }
            }
            if (!merged) {
                Cand c = new Cand();
                c.first = run.get(0);
                c.d = d;
                c.n = run.size();
                c.votes = 1;
                cands.add(c);
            }
        }
        Cand best = null;
        for (Cand c : cands) {
            if (best == null || c.votes > best.votes) best = c;
        }
        if (best == null || best.votes < 2) return null;
        double size = best.d;

        // 왼쪽 후보들 (경계가 8~9개면 어디가 판의 가장자리인지 헷갈려서 여러 후보를 만든다)
        List<Double> lefts = new ArrayList<>();
        for (int m = 0; m <= best.n - 7; m++) {
            double l = best.first + m * size - size;
            if (l >= -8 && l + 8 * size <= w + 8) lefts.add(l);
        }
        if (lefts.isEmpty()) return null;

        // 2) 칸 모서리 쪽을 세로로 훑어서 줄 경계(위쪽 위치) 찾기
        Geo bestGeo = null;
        int bestScore = 0;
        for (int col = 0; col < 7; col++) {
            int x = (int) (lefts.get(0) + (col + 0.92) * size);
            if (x < 0 || x >= w) continue;
            List<Integer> bounds = new ArrayList<>();
            int prev = p.rgb(x, (int) (h * 0.08));
            int lastB = -100;
            for (int y = (int) (h * 0.08) + 1; y < (int) (h * 0.95); y++) {
                int c = p.rgb(x, y);
                if (dist(c, prev) > DIFF) {
                    if (y - lastB > 3) {
                        bounds.add(y);
                        lastB = y;
                    }
                }
                prev = c;
            }
            List<Double> run = findRun(bounds, size - 3, size + 3);
            if (run == null) continue;
            double step = runStep(run);
            for (int m = 0; m <= run.size() - 7; m++) {
                double top = run.get(0) + m * step - step;
                if (top < 0 || top + 8 * step > h) continue;
                for (double left : lefts) {
                    int score = checkerScore(p, left, top, step);
                    if (score > bestScore) {
                        bestScore = score;
                        bestGeo = new Geo(left, top, step);
                    }
                }
            }
            if (bestScore >= 60) break;
        }
        return bestScore >= 56 ? bestGeo : null;
    }
}
