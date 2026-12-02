package com.mabil.chessguide;

/**
 * 화면 사진에서 "어느 칸에 말이 있는지"만 읽는다. (말 모양은 몰라도 돼!)
 * 칸 번호는 화면 기준: 0 = 맨 위 왼쪽 칸, 63 = 맨 아래 오른쪽 칸 (줄 * 8 + 칸)
 */
public final class BoardReader {

    /** 화면의 (x, y) 점 색을 0xRRGGBB 로 알려주는 도우미 */
    public interface Pixels {
        int rgb(int x, int y);
    }

    public static final class Observation {
        public final boolean[] occ = new boolean[64];
        public final float[] lum = new float[64]; // 말이 있는 칸의 평균 밝기 (흰 말은 밝고 검은 말은 어두워)
    }

    // 말이 있다고 보는 기준
    private static final int COLOR_DIFF = 48;        // 배경색과 이만큼 다르면 "말 픽셀"
    private static final double OCC_FRACTION = 0.13; // 말 픽셀이 이만큼 이상이면 "말 있음"

    /**
     * @param left 체스판 왼쪽 끝 (화면 픽셀)
     * @param top  체스판 위쪽 끝
     * @param size 한 칸 크기
     */
    public static Observation read(Pixels p, double left, double top, double size) {
        Observation o = new Observation();
        int step = Math.max(2, (int) (size / 28));
        for (int r = 0; r < 8; r++) {
            for (int c = 0; c < 8; c++) {
                double x0 = left + c * size;
                double y0 = top + r * size;

                // 1) 네 모서리 근처에서 배경색을 알아낸다 (말은 모서리까지 안 와)
                int sr = 0, sg = 0, sb = 0, n = 0;
                double[] fx = {0.12, 0.78};
                double[] fy = {0.12, 0.78};
                for (double ax : fx) {
                    for (double ay : fy) {
                        for (int i = 0; i < 5; i++) {
                            for (int j = 0; j < 5; j++) {
                                int x = (int) (x0 + size * (ax + 0.1 * i / 4));
                                int y = (int) (y0 + size * (ay + 0.1 * j / 4));
                                int rgb = p.rgb(x, y);
                                sr += (rgb >> 16) & 255;
                                sg += (rgb >> 8) & 255;
                                sb += rgb & 255;
                                n++;
                            }
                        }
                    }
                }
                double br = sr / (double) n, bg = sg / (double) n, bb = sb / (double) n;

                // 2) 칸 가운데에서 배경과 다른 픽셀이 얼마나 되는지 센다
                int total = 0, dev = 0;
                double lumSum = 0;
                int xa = (int) (x0 + size * 0.2), xb = (int) (x0 + size * 0.8);
                int ya = (int) (y0 + size * 0.2), yb = (int) (y0 + size * 0.8);
                for (int x = xa; x < xb; x += step) {
                    for (int y = ya; y < yb; y += step) {
                        int rgb = p.rgb(x, y);
                        int pr = (rgb >> 16) & 255, pg = (rgb >> 8) & 255, pb = rgb & 255;
                        total++;
                        double d = Math.abs(pr - br) + Math.abs(pg - bg) + Math.abs(pb - bb);
                        if (d > COLOR_DIFF) {
                            dev++;
                            lumSum += 0.299 * pr + 0.587 * pg + 0.114 * pb;
                        }
                    }
                }
                int idx = r * 8 + c;
                if (total > 0 && dev / (double) total > OCC_FRACTION) {
                    o.occ[idx] = true;
                    o.lum[idx] = (float) (lumSum / dev);
                }
            }
        }
        return o;
    }
}
