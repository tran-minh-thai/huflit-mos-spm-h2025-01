package vn.huflit.mosspm.core;

import vn.huflit.mosspm.common.ExperimentConfig;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;

/**
 * Extended CHUSP - thuat toan tinh duoc dung lam baseline danh gia tinh dung dan cua MOS-SPM.
 *
 * <p>Khac voi MOS-SPM, CHUSP khong xu ly luong: toan bo CSDL duoc nap vao RAM va duyet
 * theo kieu mo rong I/E truyen thong, danh gia ho tro, huu ich va do thuong xuyen.
 */
public class ExtendedChusp {

    private String datasetName, datasetPath, utilityPath;
    private double minSup, minUtil;
    private int maxReg, maxLength;
    private int totalRuns = 1, warmUpRuns = 0;

    private int patternCount = 0;
    private long totalExecutionTime = 0;
    private long globalIoTime = 0;
    private double maxMemory = 0;

    private Map<Integer, Double> itemUtilityMap = new HashMap<>();

    // Bo dem dung chung cho sid trong de quy, tranh cap phat mang nhieu lan.
    private int[] sharedSidsBuffer;

    public static void main(String[] args) throws IOException {
        String cfg = args.length > 0 ? args[0] : "configs/sign.properties";
        new ExtendedChusp().runAlgorithm(cfg);
    }

    public void runAlgorithm(String configFilePath) throws IOException {
        if (!loadConfig(configFilePath)) return;

        Properties props = ExperimentConfig.load(configFilePath);
        Path outDir = ExperimentConfig.outputDir(props);
        String outputFileName = outDir.resolve("extended_chusp_" + this.datasetName + ".txt").toString();

        loadExternalUtilities(this.utilityPath);

        // Nap toan bo CSDL vao RAM.
        List<Sequence> database = loadDatasetSPMF(this.datasetPath);

        long sumTimeAfterWarmUp = 0;
        double peakMemoryAfterWarmUp = 0;
        int finalPatternCount = 0;

        System.out.println("Bat dau Extended CHUSP | Dataset: " + datasetName
                + " | Total runs: " + totalRuns + " | Warm-up: " + warmUpRuns);

        for (int run = 1; run <= totalRuns; run++) {
            boolean isLastRun = (run == totalRuns);
            boolean isMeasured = (run > warmUpRuns);

            totalExecutionTime = 0;
            globalIoTime = 0;
            maxMemory = 0;
            patternCount = 0;
            System.gc();

            if (isLastRun) {
                try (BufferedWriter bw = new BufferedWriter(new FileWriter(outputFileName))) {
                    long sTime = System.currentTimeMillis();
                    mineBaseCHUSP(database, bw, isLastRun);
                    totalExecutionTime = (System.currentTimeMillis() - sTime) - globalIoTime;
                    checkMemory();
                    finalPatternCount = patternCount;
                }
            } else {
                long sTime = System.currentTimeMillis();
                mineBaseCHUSP(database, null, isLastRun);
                totalExecutionTime = (System.currentTimeMillis() - sTime) - globalIoTime;
                checkMemory();
            }

            if (isMeasured) {
                sumTimeAfterWarmUp += totalExecutionTime;
                peakMemoryAfterWarmUp = Math.max(peakMemoryAfterWarmUp, maxMemory);
            }
            System.out.println(" - Run " + run
                    + " | Runtime: " + totalExecutionTime + "ms"
                    + " | Peak RAM: " + String.format("%.2f", maxMemory) + "MB"
                    + (!isMeasured ? " (Warm-up)" : ""));
        }

        int measuredRuns = totalRuns - warmUpRuns;
        long avgTime = measuredRuns > 0 ? sumTimeAfterWarmUp / measuredRuns : totalExecutionTime;
        double finalMemory = measuredRuns > 0 ? peakMemoryAfterWarmUp : maxMemory;

        try (BufferedWriter bw = new BufferedWriter(new FileWriter(outputFileName, true))) {
            writeSummary(bw, avgTime, finalMemory, finalPatternCount, measuredRuns);
        }

        System.out.println("Hoan tat. Ket qua luu tai: " + outputFileName);
    }

    private boolean loadConfig(String path) {
        Properties p = new Properties();
        try (BufferedReader br = new BufferedReader(new FileReader(path))) {
            p.load(br);
            datasetName = p.getProperty("DATASET_NAME");
            datasetPath = p.getProperty("DATASET_PATH");
            utilityPath = p.getProperty("DATASET_PATH_UTIL");
            minSup = Double.parseDouble(p.getProperty("MIN_SUP"));
            minUtil = Double.parseDouble(p.getProperty("MIN_UTIL"));
            maxReg = Integer.parseInt(p.getProperty("MAX_REG"));
            maxLength = Integer.parseInt(p.getProperty("MAX_LENGTH"));
            totalRuns = ExperimentConfig.intOr(p, "TOTAL_RUNS", 1);
            warmUpRuns = ExperimentConfig.intOr(p, "WARM_UP_RUNS", 0);
            return true;
        } catch (Exception e) {
            System.err.println("Khong doc duoc cau hinh: " + path + " - " + e.getMessage());
            return false;
        }
    }

    private void loadExternalUtilities(String path) {
        try (BufferedReader br = new BufferedReader(new FileReader(path))) {
            String line;
            while ((line = br.readLine()) != null) {
                if (line.trim().isEmpty() || line.startsWith("#")) continue;
                String[] parts = line.split("[,\\s]+");
                if (parts.length < 2) continue;
                if (parts.length >= 3) {
                    int id = Integer.parseInt(parts[0].trim());
                    double iu = Double.parseDouble(parts[1].trim());
                    double eu = Double.parseDouble(parts[2].trim());
                    itemUtilityMap.put(id, iu * eu);
                } else {
                    int id = Integer.parseInt(parts[0].trim());
                    double util = Double.parseDouble(parts[1].trim());
                    itemUtilityMap.put(id, util);
                }
            }
        } catch (Exception e) {
            System.err.println("Loi doc file utility: " + path + " - " + e.getMessage());
        }
    }

    private List<Sequence> loadDatasetSPMF(String path) {
        List<Sequence> db = new ArrayList<>();
        int sidCounter = 1;
        try (BufferedReader br = new BufferedReader(new FileReader(path))) {
            String line;
            while ((line = br.readLine()) != null) {
                if (line.trim().isEmpty() || line.startsWith("#") || line.startsWith("@")) continue;
                Sequence seq = parseSequenceFast(line, sidCounter);
                if (seq != null) {
                    db.add(seq);
                    sidCounter++;
                }
            }
        } catch (IOException e) {
            System.err.println("Loi doc dataset: " + path + " - " + e.getMessage());
        }
        return db;
    }

    private Sequence parseSequenceFast(String line, int sid) {
        int len = line.length();
        int i = 0;
        List<int[]> tempItemsets = new ArrayList<>();
        List<double[]> tempUtils = new ArrayList<>();

        int[] currentItems = new int[100];
        double[] currentUtils = new double[100];
        int cSize = 0;

        while (i < len) {
            while (i < len && line.charAt(i) == ' ') i++;
            if (i >= len) break;

            boolean isNegative = false;
            if (line.charAt(i) == '-') { isNegative = true; i++; }

            int val = 0;
            while (i < len && line.charAt(i) >= '0' && line.charAt(i) <= '9') {
                val = val * 10 + (line.charAt(i) - '0');
                i++;
            }

            while (i < len && line.charAt(i) != ' ') i++;

            if (isNegative) {
                if (val == 1) {
                    if (cSize > 0) {
                        sortItemset(currentItems, currentUtils, cSize);
                        tempItemsets.add(Arrays.copyOf(currentItems, cSize));
                        tempUtils.add(Arrays.copyOf(currentUtils, cSize));
                        cSize = 0;
                    }
                } else if (val == 2) {
                    break;
                }
            } else {
                if (cSize == currentItems.length) {
                    currentItems = Arrays.copyOf(currentItems, cSize * 2);
                    currentUtils = Arrays.copyOf(currentUtils, cSize * 2);
                }
                currentItems[cSize] = val;
                currentUtils[cSize] = itemUtilityMap.getOrDefault(val, 0.0);
                cSize++;
            }
        }

        if (tempItemsets.isEmpty()) return null;

        Sequence seq = new Sequence(sid);
        seq.itemsets = tempItemsets.toArray(new int[0][]);
        seq.utilities = tempUtils.toArray(new double[0][]);
        return seq;
    }

    private void sortItemset(int[] items, double[] utils, int size) {
        // Insertion sort - itemset thuong rat ngan nen hieu qua hon Arrays.sort.
        for (int i = 1; i < size; i++) {
            int keyItem = items[i];
            double keyUtil = utils[i];
            int j = i - 1;
            while (j >= 0 && items[j] > keyItem) {
                items[j + 1] = items[j];
                utils[j + 1] = utils[j];
                j--;
            }
            items[j + 1] = keyItem;
            utils[j + 1] = keyUtil;
        }
    }

    private void mineBaseCHUSP(List<Sequence> database, BufferedWriter bw, boolean isLastRun) throws IOException {
        int dbSize = database.size();
        sharedSidsBuffer = new int[dbSize];

        Map<Integer, Integer> itemSup = new HashMap<>();
        for (Sequence seq : database) {
            Set<Integer> seen = new HashSet<>();
            for (int[] is : seq.itemsets) {
                for (int it : is) seen.add(it);
            }
            for (int item : seen) itemSup.put(item, itemSup.getOrDefault(item, 0) + 1);
        }

        List<Integer> freqItems = new ArrayList<>();
        for (Map.Entry<Integer, Integer> entry : itemSup.entrySet()) {
            if (entry.getValue() >= minSup) freqItems.add(entry.getKey());
        }
        Collections.sort(freqItems);

        int[] patBuf = new int[maxLength];
        boolean[] isSameBuf = new boolean[maxLength];

        for (int item : freqItems) {
            patBuf[0] = item;
            isSameBuf[0] = false;
            evaluateAndRecurse(patBuf, isSameBuf, 1, database, dbSize, freqItems, bw, isLastRun);
        }
    }

    private void evaluateAndRecurse(int[] patBuf, boolean[] isSameBuf, int depth,
                                    List<Sequence> database, int dbSize,
                                    List<Integer> freqItems, BufferedWriter bw, boolean isLastRun) throws IOException {
        int sup = 0;
        double util = 0;

        for (Sequence seq : database) {
            double uMax = calculateMaxUtility(patBuf, isSameBuf, depth, 0, seq, 0);
            if (uMax >= 0) {
                sharedSidsBuffer[sup] = seq.sid;
                util += uMax;
                sup++;
            }
        }

        if (sup >= minSup) {
            // Epsilon bu sai so cong don dau cham dong.
            if (util + 1e-5 >= minUtil) {
                int reg = calculateRegArray(sharedSidsBuffer, sup, 1, dbSize);
                if (reg <= maxReg) {
                    patternCount++;
                    if (isLastRun && bw != null) {
                        long sIO = System.currentTimeMillis();
                        String pStr = buildPatternString(patBuf, isSameBuf, depth);
                        bw.write(pStr + " #UTIL: " + util + " #SUP: " + sup + " #REG: " + reg + "\n");
                        globalIoTime += (System.currentTimeMillis() - sIO);
                    }
                }
            }
            if (depth < maxLength) {
                for (int item : freqItems) {
                    patBuf[depth] = item; isSameBuf[depth] = false;
                    evaluateAndRecurse(patBuf, isSameBuf, depth + 1, database, dbSize, freqItems, bw, isLastRun);
                }
                int lastItem = patBuf[depth - 1];
                for (int item : freqItems) {
                    if (item > lastItem) {
                        patBuf[depth] = item; isSameBuf[depth] = true;
                        evaluateAndRecurse(patBuf, isSameBuf, depth + 1, database, dbSize, freqItems, bw, isLastRun);
                    }
                }
            }
        }
    }

    private double calculateMaxUtility(int[] pat, boolean[] isSame, int patLen, int pStart, Sequence s, int si) {
        if (pStart == patLen) return 0.0;
        if (si == s.itemsets.length) return -1.0;

        double max = -1.0;
        int pEnd = pStart + 1;
        while (pEnd < patLen && isSame[pEnd]) pEnd++;

        int[] sIs = s.itemsets[si];
        double[] sUtils = s.utilities[si];

        if (isSubset(pat, pStart, pEnd, sIs)) {
            double u = getU(pat, pStart, pEnd, sIs, sUtils);
            double next = calculateMaxUtility(pat, isSame, patLen, pEnd, s, si + 1);
            if (next != -1.0) max = Math.max(max, u + next);
        }
        double skip = calculateMaxUtility(pat, isSame, patLen, pStart, s, si + 1);
        return Math.max(max, skip);
    }

    private boolean isSubset(int[] pat, int pStart, int pEnd, int[] sIs) {
        int i = pStart, j = 0;
        while (i < pEnd && j < sIs.length) {
            if (pat[i] == sIs[j]) { i++; j++; }
            else if (pat[i] > sIs[j]) j++;
            else return false;
        }
        return i == pEnd;
    }

    private double getU(int[] pat, int pStart, int pEnd, int[] sIs, double[] sUtils) {
        double sum = 0;
        int i = pStart, j = 0;
        while (i < pEnd && j < sIs.length) {
            if (pat[i] == sIs[j]) { sum += sUtils[j]; i++; j++; }
            else j++;
        }
        return sum;
    }

    private String buildPatternString(int[] pat, boolean[] isSame, int len) {
        StringBuilder sb = new StringBuilder("<");
        for (int i = 0; i < len; i++) {
            if (i == 0 || !isSame[i]) sb.append("(");
            sb.append(pat[i]);
            if (i == len - 1 || !isSame[i + 1]) {
                sb.append(")");
                if (i < len - 1) sb.append("; ");
            } else {
                sb.append(",");
            }
        }
        return sb.append(">").toString();
    }

    private int calculateRegArray(int[] sids, int size, int start, int end) {
        if (size == 0) return Integer.MAX_VALUE;
        int max = sids[0] - start + 1;
        for (int i = 0; i < size - 1; i++) {
            max = Math.max(max, sids[i + 1] - sids[i]);
        }
        return Math.max(max, end - sids[size - 1] + 1);
    }

    private void writeSummary(BufferedWriter bw, long avgTime, double finalMemory,
                              int finalPatternCount, int measuredRuns) throws IOException {
        bw.write("\n===================================================\n");
        bw.write("SUMMARY STATISTICS (Extended CHUSP)\n");
        bw.write("===================================================\n");
        bw.write("Dataset: " + datasetName + "\n");
        bw.write("MIN_SUP: " + minSup + "\n");
        bw.write("MIN_UTIL: " + minUtil + "\n");
        bw.write("MAX_REG: " + maxReg + "\n");
        bw.write("MAX_LENGTH: " + maxLength + "\n");
        bw.write("---------------------------------------------------\n");
        bw.write("Total Runs: " + totalRuns + " | Warm-up Runs: " + warmUpRuns
                + " | Measured: " + measuredRuns + "\n");
        bw.write("Average Runtime: " + avgTime + " ms\n");
        bw.write("Peak Memory: " + String.format("%.2f", finalMemory) + " MB\n");
        bw.write("Total Patterns: " + finalPatternCount + "\n");
        bw.write("===================================================\n");
    }

    private void checkMemory() {
        Runtime r = Runtime.getRuntime();
        double m = (r.totalMemory() - r.freeMemory()) / 1024.0 / 1024.0;
        if (m > maxMemory) maxMemory = m;
    }

    /** Mot chuoi voi cac itemset luu duoi dang mang nguyen thuy de tang toc duyet. */
    static final class Sequence {
        final int sid;
        int[][] itemsets;
        double[][] utilities;
        Sequence(int id) { this.sid = id; }
    }
}
