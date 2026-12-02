package com.mabil.chessguide;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * 화면에서 읽은 "말이 있는 칸" 변화로 어떤 수가 두어졌는지 알아내고,
 * 내 차례가 되면 "추천을 받아야 해!" 라고 알려준다.
 */
public final class GameTracker {

    public static final int NONE = 0;     // 할 일 없음
    public static final int CLEAR = 1;    // 초록 네모 지우기
    public static final int SUGGEST = 2;  // 내 차례! 엔진한테 물어보자
    public static final int UNSURE = 3;   // 판이 헷갈려

    public static final int WIN = 1, LOSE = 2, DRAW = 3;   // 판이 끝났을 때 결과

    public static final class Result {
        public int type = NONE;
        public String fen;
        public String text = "";
        public int outcome = 0;   // 판이 끝났으면 WIN / LOSE / DRAW
    }

    private Chess pos = Chess.start();
    private boolean inGame = false;
    private boolean playerWhite = true;
    private int movesPlayed = 0;
    private byte[] pending = null;
    private double lumThreshold = 145;   // 이것보다 밝으면 흰 말, 어두우면 검은 말

    // 화면에 초록(등) 네모가 덮여 있는 칸은 말 색이 달라 보여서, 덮인 만큼 되돌려서 계산한다
    private int tintA = -1, tintB = -1;
    private double tintLumA, tintLumB, tintAlpha = 0.3;

    public void setTints(int idxA, double lumA, int idxB, double lumB, double alpha) {
        tintA = idxA;
        tintB = idxB;
        tintLumA = lumA;
        tintLumB = lumB;
        tintAlpha = alpha;
    }

    public void clearTints() {
        tintA = -1;
        tintB = -1;
    }
    private int pendingCount = 0;
    private int unmatched = 0;
    private boolean unsureReported = false;
    private int hint = 0;               // 내가 추천한 수 (승급할 때 어떤 말로 바꿨는지 알려주는 단서)
    private boolean tentative = false;   // 판 시작을 놓치고 중간에 들어왔을 때, 아직 확인 안 된 상태

    /** 판이 바뀔 때마다 올라가는 숫자 (엔진이 계산하는 사이에 판이 바뀌었는지 확인용) */
    public int version = 0;

    /** 내가 추천한 수를 알려준다. 승급은 화면만 봐서는 어떤 말인지 몰라서, 추천대로 했다고 보는 거야 */
    public void setHint(int move) { hint = move; }

    /** 화면에서는 퀸이 아닌 승급(나이트, 룩, 비숍)을 구분 못 해서, 추천한 수가 아니면 퀸만 쓴다 */
    private boolean skip(int m) {
        int pr = Chess.promo(m);
        return pr >= 2 && pr <= 4 && m != hint;
    }

    public boolean isPlayerWhite() { return playerWhite; }
    public boolean isInGame() { return inGame; }

    public void reset() {
        inGame = false;
        tentative = false;
        movesPlayed = 0;
        pending = null;
        pendingCount = 0;
        unmatched = 0;
        unsureReported = false;
        version++;
    }

    // 판 위의 칸 번호(a1=0) -> 화면 칸 번호
    private int screenIndex(int sq) {
        int file = sq & 7, rank = sq >> 3;
        int row, col;
        if (playerWhite) { row = 7 - rank; col = file; }
        else { row = rank; col = 7 - file; }
        return row * 8 + col;
    }

    /** 판 위의 칸 번호(a1=0)를 화면 칸 번호로 바꿔준다 (초록 네모 위치용) */
    public int screenIndexOf(int sq) {
        return screenIndex(sq);
    }

    public int boardIndexFromScreen(int screenIdx) {
        int row = screenIdx / 8, col = screenIdx % 8;
        int rank, file;
        if (playerWhite) { rank = 7 - row; file = col; }
        else { rank = row; file = 7 - col; }
        return rank * 8 + file;
    }

    // 칸마다 0 = 빈 칸, 1 = 흰 말, 2 = 검은 말  (색까지 봐야 "어느 말을 잡았는지" 알 수 있어)
    private byte[] stateOf(Chess c) {
        byte[] o = new byte[64];
        for (int s = 0; s < 64; s++) {
            if (c.b[s] != 0) o[screenIndex(s)] = (byte) (c.b[s] > 0 ? 1 : 2);
        }
        return o;
    }

    private byte[] stateOf(BoardReader.Observation ob) {
        byte[] o = new byte[64];
        for (int i = 0; i < 64; i++) {
            if (!ob.occ[i]) continue;
            double l = ob.lum[i];
            if (i == tintA) l = (l - tintAlpha * tintLumA) / (1 - tintAlpha);
            else if (i == tintB) l = (l - tintAlpha * tintLumB) / (1 - tintAlpha);
            o[i] = (byte) (l > lumThreshold ? 1 : 2);
        }
        return o;
    }

    private static boolean isStartPattern(boolean[] occ) {
        for (int i = 0; i < 64; i++) {
            int row = i / 8;
            boolean should = row <= 1 || row >= 6;
            if (occ[i] != should) return false;
        }
        return true;
    }

    private static double avgLum(float[] lum, int rowFrom, int rowTo) {
        double s = 0;
        int n = 0;
        for (int r = rowFrom; r <= rowTo; r++) {
            for (int c = 0; c < 8; c++) { s += lum[r * 8 + c]; n++; }
        }
        return s / n;
    }

    /** 이 판에서 둘 차례인 쪽이 한 수로 체크메이트할 수 있는가 */
    private static boolean canMateInOne(Chess p) {
        for (int m : p.legalMoves()) {
            Chess q = p.play(m);
            if (q.legalMoves().isEmpty() && q.inCheck(q.side)) return true;
        }
        return false;
    }

    /** 말이 처음처럼 위·아래에 모여 있는 판인가 (양쪽 말 개수가 16개 근처, 위/아래 두 줄에 말이 있음) */
    private static boolean looksLikeEarlyGame(BoardReader.Observation o) {
        int top = 0, bottom = 0, total = 0;
        for (int i = 0; i < 64; i++) {
            if (!o.occ[i]) continue;
            total++;
            if (i / 8 <= 1) top++;
            if (i / 8 >= 6) bottom++;
        }
        return total >= 28 && top >= 10 && bottom >= 10;
    }

    private static double avgPieceLum(BoardReader.Observation o, int rowFrom, int rowTo) {
        double s = 0;
        int n = 0;
        for (int r = rowFrom; r <= rowTo; r++) {
            for (int c = 0; c < 8; c++) {
                if (o.occ[r * 8 + c]) { s += o.lum[r * 8 + c]; n++; }
            }
        }
        return n == 0 ? 145 : s / n;
    }

    /** 지금 판에서 내 색깔 */
    private int playerColor() { return playerWhite ? 1 : -1; }

    public Chess position() { return pos; }

    public Result update(BoardReader.Observation o) {
        Result res = new Result();

        // 1) 새 판 시작 모양이면 처음부터
        if (isStartPattern(o.occ)) {
            double bottom = avgLum(o.lum, 6, 7), top = avgLum(o.lum, 0, 1);
            boolean white = bottom > top;
            if (!inGame || white != playerWhite || movesPlayed > 0) {
                pos = Chess.start();
                inGame = true;
                tentative = false;
                lumThreshold = (bottom + top) / 2;
                playerWhite = white;
                movesPlayed = 0;
                pending = null;
                pendingCount = 0;
                unmatched = 0;
                unsureReported = false;
                version++;
                if (white) {
                    res.type = SUGGEST;
                    res.fen = pos.toFen();
                    res.text = "새 판! 내가 흰색이야";
                } else {
                    res.type = CLEAR;
                    res.text = "새 판! 내가 검은색, 상대가 먼저 둬";
                }
            }
            return res;
        }

        if (!inGame) {
            // 흑으로 시작하면 앱이 켜질 때쯤 상대가 이미 첫 수를 둔 뒤일 수 있어.
            // 처음 모양에서 1~3수 이내면 중간에 들어온 걸로 보고 이어서 따라간다
            if (!looksLikeEarlyGame(o)) {
                res.text = "새 판이 시작되길 기다리는 중";
                return res;
            }
            double bottom = avgPieceLum(o, 6, 7), top = avgPieceLum(o, 0, 1);
            pos = Chess.start();
            playerWhite = bottom > top;
            lumThreshold = (bottom + top) / 2;
            inGame = true;
            tentative = true;
            movesPlayed = 0;
            pending = null;
            pendingCount = 0;
            unmatched = 0;
            unsureReported = false;
            version++;
        }

        // 2) 지금 판이랑 같으면 아무 일 없음
        byte[] seen = stateOf(o);
        byte[] expected = stateOf(pos);
        if (Arrays.equals(expected, seen)) {
            pending = null;
            pendingCount = 0;
            unmatched = 0;
            unsureReported = false;
            return res;
        }

        // 3) 달라졌으면 2번 연속 같은 모습일 때만 믿는다 (말이 움직이는 중일 수 있어서)
        if (pending != null && Arrays.equals(pending, seen)) {
            pendingCount++;
        } else {
            pending = seen.clone();
            pendingCount = 1;
        }
        if (pendingCount < 2) return res;

        List<Integer> seq = findSequence(seen);
        if (seq != null) {
            tentative = false;
            for (int m : seq) pos = pos.play(m);
            movesPlayed += seq.size();
            version++;
            pending = null;
            pendingCount = 0;
            unmatched = 0;
            unsureReported = false;
            if (pos.legalMoves().isEmpty()) {
                res.type = CLEAR;
                if (pos.inCheck(pos.side)) {
                    boolean iWon = pos.side != playerColor();   // 체크메이트 당한 쪽이 지는 거야
                    res.outcome = iWon ? WIN : LOSE;
                    res.text = iWon ? "체크메이트! 내가 이겼어 🏆" : "체크메이트... 졌어. 다음엔 이기자 💪";
                } else {
                    res.outcome = DRAW;
                    res.text = "무승부로 끝났어";
                }
            } else if (pos.side == playerColor()) {
                res.type = SUGGEST;
                res.fen = pos.toFen();
                res.text = "내 차례!";
            } else {
                res.type = CLEAR;
                res.text = "상대가 두길 기다리는 중";
            }
            return res;
        }

        unmatched++;
        // 체크메이트를 두는 순간 듀오링고가 결과 창으로 판을 덮어버려서 마지막 수를 못 볼 때가 있어.
        // 내 차례에 한 수로 체크메이트할 수 있는 판이었는데 판이 갑자기 안 읽히면, 내가 이긴 걸로 본다
        if (!tentative && unmatched >= 2 && pos.side == playerColor() && canMateInOne(pos)) {
            inGame = false;
            pending = null;
            pendingCount = 0;
            unmatched = 0;
            version++;
            res.type = CLEAR;
            res.outcome = WIN;
            res.text = "체크메이트! 내가 이겼어 🏆";
            return res;
        }
        if (tentative && unmatched >= 6) {
            // 처음 모양에서 이어지는 판이 아니었어 -> 다음 새 판을 기다리자
            tentative = false;
            inGame = false;
            pending = null;
            pendingCount = 0;
            unmatched = 0;
            version++;
            res.text = "새 판이 시작되길 기다리는 중";
            return res;
        }
        if (unmatched >= 6 && !unsureReported) {
            unsureReported = true;
            res.type = UNSURE;
            res.text = "판이 헷갈려. 말이 움직이는 중이거나 승급 선택 중일 수 있어";
        }
        return res;
    }

    /** 지금 판에서 1~3수 두면 화면과 똑같아지는 수 순서를 찾는다 */
    private List<Integer> findSequence(byte[] target) {
        // 내가 추천한 수대로 뒀으면 그걸 먼저 믿는다
        if (hint != 0 && pos.side == playerColor() && pos.legalMoves().contains(hint)
                && Arrays.equals(stateOf(pos.play(hint)), target)) {
            return single(hint);
        }
        for (int m1 : pos.legalMoves()) {
            if (skip(m1)) continue;
            Chess p1 = pos.play(m1);
            if (Arrays.equals(stateOf(p1), target)) return single(m1);
        }
        for (int m1 : pos.legalMoves()) {
            if (skip(m1)) continue;
            Chess p1 = pos.play(m1);
            for (int m2 : p1.legalMoves()) {
                if (skip(m2)) continue;
                Chess p2 = p1.play(m2);
                if (Arrays.equals(stateOf(p2), target)) return pair(m1, m2, 0);
            }
        }
        for (int m1 : pos.legalMoves()) {
            if (skip(m1)) continue;
            Chess p1 = pos.play(m1);
            for (int m2 : p1.legalMoves()) {
                if (skip(m2)) continue;
                Chess p2 = p1.play(m2);
                for (int m3 : p2.legalMoves()) {
                    if (skip(m3)) continue;
                    Chess p3 = p2.play(m3);
                    if (Arrays.equals(stateOf(p3), target)) return pair(m1, m2, m3);
                }
            }
        }
        return null;
    }

    private static List<Integer> single(int a) {
        List<Integer> l = new ArrayList<>();
        l.add(a);
        return l;
    }

    private static List<Integer> pair(int a, int b, int c) {
        List<Integer> l = new ArrayList<>();
        l.add(a);
        l.add(b);
        if (c != 0) l.add(c);
        return l;
    }
}
