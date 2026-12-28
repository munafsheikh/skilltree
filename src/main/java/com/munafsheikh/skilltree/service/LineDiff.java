package com.munafsheikh.skilltree.service;

import java.util.ArrayList;
import java.util.List;

/** Line-based diff (longest common subsequence) between two versions of a skill. */
public final class LineDiff {

    private static final long MAX_CELLS = 4_000_000;

    public enum Op { SAME, ADD, REMOVE }

    public record Line(Op op, String text) {
    }

    private LineDiff() {
    }

    public static List<Line> diff(String before, String after) {
        String[] a = before.split("\n", -1);
        String[] b = after.split("\n", -1);
        int start = 0;
        while (start < a.length && start < b.length && a[start].equals(b[start])) {
            start++;
        }
        int endA = a.length;
        int endB = b.length;
        while (endA > start && endB > start && a[endA - 1].equals(b[endB - 1])) {
            endA--;
            endB--;
        }
        List<Line> out = new ArrayList<>();
        for (int i = 0; i < start; i++) {
            out.add(new Line(Op.SAME, a[i]));
        }
        int n = endA - start;
        int m = endB - start;
        if ((long) n * m > MAX_CELLS) {
            // Too large to align: show the changed block as replaced.
            for (int i = start; i < endA; i++) {
                out.add(new Line(Op.REMOVE, a[i]));
            }
            for (int j = start; j < endB; j++) {
                out.add(new Line(Op.ADD, b[j]));
            }
        } else {
            int[][] lcs = new int[n + 1][m + 1];
            for (int i = n - 1; i >= 0; i--) {
                for (int j = m - 1; j >= 0; j--) {
                    lcs[i][j] = a[start + i].equals(b[start + j])
                            ? lcs[i + 1][j + 1] + 1
                            : Math.max(lcs[i + 1][j], lcs[i][j + 1]);
                }
            }
            int i = 0;
            int j = 0;
            while (i < n || j < m) {
                if (i < n && j < m && a[start + i].equals(b[start + j])) {
                    out.add(new Line(Op.SAME, a[start + i]));
                    i++;
                    j++;
                } else if (i < n && (j == m || lcs[i + 1][j] >= lcs[i][j + 1])) {
                    out.add(new Line(Op.REMOVE, a[start + i++]));
                } else {
                    out.add(new Line(Op.ADD, b[start + j++]));
                }
            }
        }
        for (int i = endA; i < a.length; i++) {
            out.add(new Line(Op.SAME, a[i]));
        }
        return out;
    }
}
