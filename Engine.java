package com.mabil.chessguide;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.util.ArrayList;
import java.util.List;

/** 스톡피시(Stockfish) 엔진과 UCI 글자로 대화하는 도우미 */
public final class Engine {
    /** 마지막 계산에서 엔진이 말한 점수 (지금 둘 사람 기준). mate가 있으면 mate가 우선 */
    public volatile int lastCp = 0;
    public volatile int lastMate = 0;      // 0이면 메이트 없음, +N이면 N수 안에 이김, -N이면 N수 안에 짐
    public volatile boolean hasScore = false;

    private Process proc;
    private BufferedReader in;
    private Writer out;

    public synchronized boolean isRunning() {
        return proc != null;
    }

    /** 엔진을 켠다. 실패하면 false */
    public synchronized boolean start(File binary, int threads, int hashMb) {
        stop();
        try {
            if (!binary.exists()) return false;
            ProcessBuilder pb = new ProcessBuilder(binary.getAbsolutePath());
            pb.redirectErrorStream(true);
            proc = pb.start();
            in = new BufferedReader(new InputStreamReader(proc.getInputStream()));
            out = new OutputStreamWriter(proc.getOutputStream());
            send("uci");
            if (waitFor("uciok", 30000) == null) { stop(); return false; }
            send("setoption name Threads value " + threads);
            send("setoption name Hash value " + hashMb);
            send("isready");
            if (waitFor("readyok", 30000) == null) { stop(); return false; }
            return true;
        } catch (Exception e) {
            stop();
            return false;
        }
    }

    /** 엔진이 고른 후보 수 하나 (점수는 지금 둘 사람 기준) */
    public static final class Cand {
        public String uci;
        public int cp;
        public int mate;     // 0이면 메이트 없음, +N이면 N수 안에 이김, -N이면 N수 안에 짐
        public int depth;

        /** 비교하기 쉽게 한 숫자로: 메이트는 아주 크게 */
        public int eval() {
            if (mate > 0) return 100000 - mate;
            if (mate < 0) return -100000 - mate;
            return cp;
        }
    }

    /** 이 판(FEN)에서 가장 좋은 수를 "e2e4" 같은 글자로 돌려준다. 못 찾으면 null */
    public synchronized String bestMove(String fen, int moveTimeMs) {
        List<Cand> c = analyze(fen, moveTimeMs, 1);
        return c == null || c.isEmpty() ? null : c.get(0).uci;
    }

    /**
     * 후보 수를 multiPv개까지 점수와 함께 돌려준다 (제일 좋은 수가 맨 앞).
     * 같은 생각 시간 안에서 여러 후보를 보기 때문에, multiPv가 1이면 가장 강하게 찾아.
     */
    public synchronized List<Cand> analyze(String fen, int moveTimeMs, int multiPv) {
        if (proc == null) return null;
        try {
            int n = Math.max(1, Math.min(10, multiPv));
            send("setoption name MultiPV value " + n);
            send("position fen " + fen);
            send("go movetime " + moveTimeMs);
            hasScore = false;
            lastCp = 0;
            lastMate = 0;
            Cand[] slots = new Cand[n];
            String line = waitInfo("bestmove", moveTimeMs + 15000, slots);
            if (line == null) return null;
            String[] t = line.split("\\s+");
            if (t.length < 2 || t[1].equals("(none)") || t[1].equals("0000")) return null;
            String best = t[1];

            List<Cand> out = new ArrayList<Cand>();
            for (Cand c : slots) {
                if (c != null && c.uci != null) out.add(c);
            }
            if (out.isEmpty() || !out.get(0).uci.equals(best)) {
                // 점수 줄을 못 받았거나 순서가 다르면 bestmove를 맨 앞에 둔다
                Cand b = new Cand();
                b.uci = best;
                for (Cand c : out) {
                    if (c.uci.equals(best)) { b = c; break; }
                }
                out.remove(b);
                out.add(0, b);
            }
            Cand top = out.get(0);
            lastCp = top.cp;
            lastMate = top.mate;
            hasScore = true;
            return out;
        } catch (Exception e) {
            return null;
        }
    }

    /** "info ... multipv K ... score cp X ... pv e2e4 ..." 한 줄을 읽어서 후보 칸에 넣는다 */
    static void parseInfo(String line, Cand[] slots) {
        if (!line.startsWith("info") || !line.contains(" score ") || !line.contains(" pv ")) return;
        if (line.contains("lowerbound") || line.contains("upperbound")) return;
        String[] t = line.split("\\s+");
        int idx = 1, depth = 0, cp = 0, mate = 0;
        boolean got = false;
        String move = null;
        for (int i = 0; i < t.length - 1; i++) {
            try {
                if (t[i].equals("multipv")) idx = Integer.parseInt(t[i + 1]);
                else if (t[i].equals("depth")) depth = Integer.parseInt(t[i + 1]);
                else if (t[i].equals("score") && i + 2 < t.length) {
                    int v = Integer.parseInt(t[i + 2]);
                    if (t[i + 1].equals("cp")) { cp = v; mate = 0; got = true; }
                    else if (t[i + 1].equals("mate")) { mate = v; cp = 0; got = true; }
                } else if (t[i].equals("pv")) {
                    move = t[i + 1];
                    break;
                }
            } catch (NumberFormatException ignored) {
            }
        }
        if (!got || move == null || idx < 1 || idx > slots.length) return;
        Cand c = new Cand();
        c.uci = move;
        c.cp = cp;
        c.mate = mate;
        c.depth = depth;
        slots[idx - 1] = c;
    }

    /** bestmove가 나올 때까지 기다리면서, 중간의 info 줄에서 후보와 점수를 모은다 */
    private String waitInfo(String prefix, long timeoutMs, Cand[] slots) throws IOException {
        long end = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < end) {
            if (in.ready()) {
                String line = in.readLine();
                if (line == null) return null;
                parseInfo(line, slots);
                if (line.startsWith(prefix)) return line;
            } else {
                try {
                    Thread.sleep(5);
                } catch (InterruptedException e) {
                    return null;
                }
            }
        }
        return null;
    }

    public synchronized void newGame() {
        if (proc == null) return;
        try {
            send("stop");
            send("ucinewgame");
            send("isready");
            waitFor("readyok", 10000);
        } catch (Exception ignored) {
        }
    }

    public synchronized void stop() {
        try {
            if (out != null) {
                send("quit");
            }
        } catch (Exception ignored) {
        }
        if (proc != null) proc.destroy();
        proc = null;
        in = null;
        out = null;
    }

    private void send(String cmd) throws IOException {
        out.write(cmd);
        out.write("\n");
        out.flush();
    }

    /** 엔진이 보내는 줄 중에서 prefix로 시작하는 줄이 나올 때까지 기다린다 */
    private String waitFor(String prefix, long timeoutMs) throws IOException {
        long end = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < end) {
            if (in.ready()) {
                String line = in.readLine();
                if (line == null) return null;
                if (line.startsWith(prefix)) return line;
            } else {
                try {
                    Thread.sleep(5);
                } catch (InterruptedException e) {
                    return null;
                }
            }
        }
        return null;
    }
}
