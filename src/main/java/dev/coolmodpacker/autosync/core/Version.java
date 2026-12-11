package dev.coolmodpacker.autosync.core;

import java.math.BigInteger;

public final class Version {

    private Version() {
    }

    public static boolean isNewer(String candidate, String current) {
        return compare(candidate, current) > 0;
    }

    public static int compare(String left, String right) {
        String a = left == null ? "" : left.trim();
        String b = right == null ? "" : right.trim();
        if (a.equalsIgnoreCase(b)) {
            return 0;
        }
        String[] pa = a.isEmpty() ? new String[0] : a.split("[^0-9A-Za-z]+");
        String[] pb = b.isEmpty() ? new String[0] : b.split("[^0-9A-Za-z]+");
        int length = Math.max(pa.length, pb.length);
        for (int i = 0; i < length; i++) {
            String x = i < pa.length ? pa[i] : "0";
            String y = i < pb.length ? pb[i] : "0";
            int result = comparePart(x, y);
            if (result != 0) {
                return result;
            }
        }
        return 0;
    }

    private static int comparePart(String left, String right) {
        boolean leftNumber = left.matches("\\d+");
        boolean rightNumber = right.matches("\\d+");
        if (leftNumber && rightNumber) {
            return new BigInteger(left).compareTo(new BigInteger(right));
        }
        if (leftNumber != rightNumber) {
            return leftNumber ? 1 : -1;
        }
        return left.compareToIgnoreCase(right);
    }
}
