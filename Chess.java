package com.mabil.chessguide;

import java.util.ArrayList;
import java.util.List;

/**
 * 아주 작은 체스 규칙 엔진 (수 만들기용).
 * 칸 번호: a1=0, b1=1 ... h1=7, a2=8 ... h8=63
 * 말: 양수=흰색, 음수=검은색 (1 폰, 2 나이트, 3 비숍, 4 룩, 5 퀸, 6 킹)
 */
public final class Chess {
    public static final int P = 1, N = 2, B = 3, R = 4, Q = 5, K = 6;

    public final int[] b = new int[64];
    public int side = 1;       // 1 = 흰색 차례, -1 = 검은색 차례
    public int castle = 15;    // 1 백킹사이드, 2 백퀸사이드, 4 흑킹사이드, 8 흑퀸사이드
    public int ep = -1;        // 앙파상 칸
    public int half = 0;
    public int full = 1;

    private static final int[][] KNIGHT = {{1, 2}, {2, 1}, {2, -1}, {1, -2}, {-1, -2}, {-2, -1}, {-2, 1}, {-1, 2}};
    private static final int[][] KING = {{1, 0}, {1, 1}, {0, 1}, {-1, 1}, {-1, 0}, {-1, -1}, {0, -1}, {1, -1}};
    private static final int[][] DIAG = {{1, 1}, {-1, 1}, {-1, -1}, {1, -1}};
    private static final int[][] ORTH = {{1, 0}, {0, 1}, {-1, 0}, {0, -1}};

    public static Chess start() {
        return fromFen("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1");
    }

    public static Chess fromFen(String fen) {
        Chess c = new Chess();
        String[] parts = fen.trim().split("\\s+");
        String[] rows = parts[0].split("/");
        for (int i = 0; i < 8; i++) {
            int rank = 7 - i;
            int file = 0;
            for (char ch : rows[i].toCharArray()) {
                if (Character.isDigit(ch)) {
                    file += ch - '0';
                } else {
                    int t = "pnbrqk".indexOf(Character.toLowerCase(ch)) + 1;
                    c.b[rank * 8 + file] = Character.isUpperCase(ch) ? t : -t;
                    file++;
                }
            }
        }
        c.side = parts.length > 1 && parts[1].equals("b") ? -1 : 1;
        c.castle = 0;
        if (parts.length > 2) {
            for (char ch : parts[2].toCharArray()) {
                if (ch == 'K') c.castle |= 1;
                if (ch == 'Q') c.castle |= 2;
                if (ch == 'k') c.castle |= 4;
                if (ch == 'q') c.castle |= 8;
            }
        }
        c.ep = -1;
        if (parts.length > 3 && !parts[3].equals("-")) {
            c.ep = (parts[3].charAt(1) - '1') * 8 + (parts[3].charAt(0) - 'a');
        }
        if (parts.length > 4) c.half = Integer.parseInt(parts[4]);
        if (parts.length > 5) c.full = Integer.parseInt(parts[5]);
        return c;
    }

    public String toFen() {
        StringBuilder sb = new StringBuilder();
        for (int rank = 7; rank >= 0; rank--) {
            int empty = 0;
            for (int file = 0; file < 8; file++) {
                int p = b[rank * 8 + file];
                if (p == 0) {
                    empty++;
                } else {
                    if (empty > 0) { sb.append(empty); empty = 0; }
                    char ch = "pnbrqk".charAt(Math.abs(p) - 1);
                    sb.append(p > 0 ? Character.toUpperCase(ch) : ch);
                }
            }
            if (empty > 0) sb.append(empty);
            if (rank > 0) sb.append('/');
        }
        sb.append(side == 1 ? " w " : " b ");
        if (castle == 0) sb.append('-');
        else {
            if ((castle & 1) != 0) sb.append('K');
            if ((castle & 2) != 0) sb.append('Q');
            if ((castle & 4) != 0) sb.append('k');
            if ((castle & 8) != 0) sb.append('q');
        }
        sb.append(' ');
        if (ep < 0) sb.append('-');
        else sb.append((char) ('a' + (ep & 7))).append((char) ('1' + (ep >> 3)));
        sb.append(' ').append(half).append(' ').append(full);
        return sb.toString();
    }

    public Chess copy() {
        Chess c = new Chess();
        System.arraycopy(b, 0, c.b, 0, 64);
        c.side = side;
        c.castle = castle;
        c.ep = ep;
        c.half = half;
        c.full = full;
        return c;
    }

    // ---- 수 (move) : from | to<<6 | promo<<12 ----
    public static int move(int from, int to, int promo) {
        return from | (to << 6) | (promo << 12);
    }

    public static int from(int m) { return m & 63; }
    public static int to(int m) { return (m >> 6) & 63; }
    public static int promo(int m) { return (m >> 12) & 7; }

    public static String sq(int s) {
        return "" + (char) ('a' + (s & 7)) + (char) ('1' + (s >> 3));
    }

    public static String uci(int m) {
        String s = sq(from(m)) + sq(to(m));
        if (promo(m) != 0) s += "??nbrq".charAt(promo(m));
        return s;
    }

    /** "e2e4" 같은 글자를 수로 바꾼다. 현재 판에서 합법인 수만 돌려주고, 없으면 -1 */
    public int parseUci(String s) {
        if (s == null || s.length() < 4) return -1;
        int f = (s.charAt(1) - '1') * 8 + (s.charAt(0) - 'a');
        int t = (s.charAt(3) - '1') * 8 + (s.charAt(2) - 'a');
        int pr = 0;
        if (s.length() > 4) pr = "  nbrq".indexOf(s.charAt(4));
        if (pr < 2) pr = 0;
        for (int m : legalMoves()) {
            if (from(m) == f && to(m) == t && promo(m) == pr) return m;
        }
        return -1;
    }

    // ---- 공격 확인 ----
    public boolean attacked(int sq, int by) {
        int f = sq & 7, r = sq >> 3;
        // 폰
        int pr = r - by; // 흰 폰은 아래쪽(rank-1)에서 위로 공격
        if (pr >= 0 && pr < 8) {
            for (int df = -1; df <= 1; df += 2) {
                int pf = f + df;
                if (pf >= 0 && pf < 8 && b[pr * 8 + pf] == by * P) return true;
            }
        }
        for (int[] d : KNIGHT) {
            int nf = f + d[0], nr = r + d[1];
            if (nf >= 0 && nf < 8 && nr >= 0 && nr < 8 && b[nr * 8 + nf] == by * N) return true;
        }
        for (int[] d : KING) {
            int nf = f + d[0], nr = r + d[1];
            if (nf >= 0 && nf < 8 && nr >= 0 && nr < 8 && b[nr * 8 + nf] == by * K) return true;
        }
        for (int[] d : DIAG) {
            int nf = f + d[0], nr = r + d[1];
            while (nf >= 0 && nf < 8 && nr >= 0 && nr < 8) {
                int p = b[nr * 8 + nf];
                if (p != 0) {
                    if (p == by * B || p == by * Q) return true;
                    break;
                }
                nf += d[0];
                nr += d[1];
            }
        }
        for (int[] d : ORTH) {
            int nf = f + d[0], nr = r + d[1];
            while (nf >= 0 && nf < 8 && nr >= 0 && nr < 8) {
                int p = b[nr * 8 + nf];
                if (p != 0) {
                    if (p == by * R || p == by * Q) return true;
                    break;
                }
                nf += d[0];
                nr += d[1];
            }
        }
        return false;
    }

    public int kingSquare(int color) {
        for (int i = 0; i < 64; i++) if (b[i] == color * K) return i;
        return -1;
    }

    public boolean inCheck(int color) {
        int k = kingSquare(color);
        return k >= 0 && attacked(k, -color);
    }

    // ---- 수 만들기 ----
    private void addPawnMove(List<Integer> out, int from, int to, int lastRank) {
        if ((to >> 3) == lastRank) {
            out.add(move(from, to, Q));
            out.add(move(from, to, R));
            out.add(move(from, to, B));
            out.add(move(from, to, N));
        } else {
            out.add(move(from, to, 0));
        }
    }

    private List<Integer> pseudoMoves() {
        List<Integer> out = new ArrayList<>(48);
        int me = side;
        for (int s = 0; s < 64; s++) {
            int p = b[s];
            if (p == 0 || (p > 0) != (me > 0)) continue;
            int t = Math.abs(p);
            int f = s & 7, r = s >> 3;
            if (t == P) {
                int dir = me;
                int startRank = me == 1 ? 1 : 6;
                int lastRank = me == 1 ? 7 : 0;
                int nr = r + dir;
                if (nr >= 0 && nr < 8) {
                    if (b[nr * 8 + f] == 0) {
                        addPawnMove(out, s, nr * 8 + f, lastRank);
                        if (r == startRank && b[(r + 2 * dir) * 8 + f] == 0) {
                            out.add(move(s, (r + 2 * dir) * 8 + f, 0));
                        }
                    }
                    for (int df = -1; df <= 1; df += 2) {
                        int nf = f + df;
                        if (nf < 0 || nf > 7) continue;
                        int to = nr * 8 + nf;
                        int tp = b[to];
                        if (tp != 0 && (tp > 0) != (me > 0)) addPawnMove(out, s, to, lastRank);
                        else if (to == ep && tp == 0) out.add(move(s, to, 0));
                    }
                }
            } else if (t == N || t == K) {
                int[][] ds = t == N ? KNIGHT : KING;
                for (int[] d : ds) {
                    int nf = f + d[0], nr = r + d[1];
                    if (nf < 0 || nf > 7 || nr < 0 || nr > 7) continue;
                    int tp = b[nr * 8 + nf];
                    if (tp == 0 || (tp > 0) != (me > 0)) out.add(move(s, nr * 8 + nf, 0));
                }
            } else {
                boolean diag = t == B || t == Q;
                boolean orth = t == R || t == Q;
                if (diag) slide(out, s, f, r, me, DIAG);
                if (orth) slide(out, s, f, r, me, ORTH);
            }
        }
        // 캐슬링
        if (me == 1 && b[4] == K && !attacked(4, -1)) {
            if ((castle & 1) != 0 && b[5] == 0 && b[6] == 0 && b[7] == R
                    && !attacked(5, -1) && !attacked(6, -1)) out.add(move(4, 6, 0));
            if ((castle & 2) != 0 && b[3] == 0 && b[2] == 0 && b[1] == 0 && b[0] == R
                    && !attacked(3, -1) && !attacked(2, -1)) out.add(move(4, 2, 0));
        } else if (me == -1 && b[60] == -K && !attacked(60, 1)) {
            if ((castle & 4) != 0 && b[61] == 0 && b[62] == 0 && b[63] == -R
                    && !attacked(61, 1) && !attacked(62, 1)) out.add(move(60, 62, 0));
            if ((castle & 8) != 0 && b[59] == 0 && b[58] == 0 && b[57] == 0 && b[56] == -R
                    && !attacked(59, 1) && !attacked(58, 1)) out.add(move(60, 58, 0));
        }
        return out;
    }

    private void slide(List<Integer> out, int s, int f, int r, int me, int[][] dirs) {
        for (int[] d : dirs) {
            int nf = f + d[0], nr = r + d[1];
            while (nf >= 0 && nf < 8 && nr >= 0 && nr < 8) {
                int tp = b[nr * 8 + nf];
                if (tp == 0) {
                    out.add(move(s, nr * 8 + nf, 0));
                } else {
                    if ((tp > 0) != (me > 0)) out.add(move(s, nr * 8 + nf, 0));
                    break;
                }
                nf += d[0];
                nr += d[1];
            }
        }
    }

    /** 수를 둔 뒤의 새 판을 돌려준다 (원래 판은 그대로) */
    public Chess play(int m) {
        Chess c = copy();
        int from = from(m), to = to(m), pr = promo(m);
        int p = c.b[from];
        int t = Math.abs(p);
        boolean capture = c.b[to] != 0;
        c.b[from] = 0;
        c.b[to] = p;
        c.ep = -1;
        if (t == P) {
            capture = capture || (to == ep && (from & 7) != (to & 7));
            if (to == ep && (from & 7) != (to & 7) && b[to] == 0) {
                c.b[to - 8 * side] = 0; // 앙파상으로 잡힌 폰
            }
            if (Math.abs(to - from) == 16) c.ep = (from + to) / 2;
            if (pr != 0) c.b[to] = side * pr;
        }
        if (t == K) {
            if (from == 4 && to == 6) { c.b[7] = 0; c.b[5] = R; }
            if (from == 4 && to == 2) { c.b[0] = 0; c.b[3] = R; }
            if (from == 60 && to == 62) { c.b[63] = 0; c.b[61] = -R; }
            if (from == 60 && to == 58) { c.b[56] = 0; c.b[59] = -R; }
        }
        // 캐슬링 권리 갱신
        if (from == 4 || to == 4) c.castle &= ~3;
        if (from == 60 || to == 60) c.castle &= ~12;
        if (from == 0 || to == 0) c.castle &= ~2;
        if (from == 7 || to == 7) c.castle &= ~1;
        if (from == 56 || to == 56) c.castle &= ~8;
        if (from == 63 || to == 63) c.castle &= ~4;
        c.half = (t == P || capture) ? 0 : half + 1;
        if (side == -1) c.full = full + 1;
        c.side = -side;
        return c;
    }

    public List<Integer> legalMoves() {
        List<Integer> out = new ArrayList<>(40);
        for (int m : pseudoMoves()) {
            Chess c = play(m);
            if (!c.inCheck(side)) out.add(m);
        }
        return out;
    }

    public static long perft(Chess c, int depth) {
        if (depth == 0) return 1;
        long n = 0;
        for (int m : c.legalMoves()) {
            n += perft(c.play(m), depth - 1);
        }
        return n;
    }
}
