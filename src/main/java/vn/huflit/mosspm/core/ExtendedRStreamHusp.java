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
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;

/**
 * Extended R-StreamHUSP - thuat toan luong baseline thich nghi tu R-StreamHUSP.
 *
 * <p>Mo phong moi truong streaming: lo > cua so, ket qua duoc tap hop tu cac lo
 * gan day. Su dung thanh phan DS-RHUS de luu cac mau "ung vien" qua nhieu lo
 * va loc khi cua so day du.
 */
public class ExtendedRStreamHusp {

    private String datasetName, datasetPath, utilityPath;
    private double minSupWindow, minUtilWindow;
    private int maxRegBatch, maxLength, batchSize, numBatchInWindow;
    private int totalRuns = 1, warmUpRuns = 0;

    private double minSupBatch, minUtilBatch;
    private long totalExecutionTime = 0;
    private double maxMemory = 0;
    private int totalPatternAcrossWindows = 0, windowCount = 0;

    private Map<Integer, Double> itemUtilityMap = new HashMap<>();
    private DSRHUSNode streamRoot;

    // Bo dem dung lai cho de quy backtrack.
    private int[][] backtrackSidsBuffer = new int[100][];
    private double[][] backtrackUtilsBuffer = new double[100][];
    private int[] mergeSidsBuffer = new int[200000];
    private double[] mergeUtilsBuffer = new double[200000];
    private final int[] EMPTY_INT_ARRAY = new int[0];
    private final double[] EMPTY_DOUBLE_ARRAY = new double[0];

    public static void main(String[] args) throws IOException {
        String cfg = args.length > 0 ? args[0] : "configs/sign.properties";
        new ExtendedRStreamHusp().runAlgorithm(cfg);
    }

    public void runAlgorithm(String configFilePath) throws IOException {
        if (!loadConfig(configFilePath)) return;

        Properties props = ExperimentConfig.load(configFilePath);
        Path outDir = ExperimentConfig.outputDir(props);
        String outputFileName = outDir.resolve("rstream_husp_" + this.datasetName + ".txt").toString();

        loadExternalUtilities(this.utilityPath);

        long sumTimeAfterWarmUp = 0;
        double peakMemoryAfterWarmUp = 0;
        int finalPatternCount = 0;

        System.out.println("Bat dau Extended R-StreamHUSP | Dataset: " + datasetName
                + " | Total runs: " + totalRuns + " | Warm-up: " + warmUpRuns);

        for (int run = 1; run <= totalRuns; run++) {
            boolean isLastRun = (run == totalRuns);
            boolean isMeasured = (run > warmUpRuns);

            streamRoot = new DSRHUSNode();
            totalExecutionTime = 0;
            maxMemory = 0;
            totalPatternAcrossWindows = 0;
            windowCount = 0;
            System.gc();

            if (isLastRun) {
                try (BufferedWriter bw = new BufferedWriter(new FileWriter(outputFileName))) {
                    processDataStream(bw, isLastRun);
                    finalPatternCount = totalPatternAcrossWindows;
                }
            } else {
                processDataStream(null, isLastRun);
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

            minSupWindow = Double.parseDouble(p.getProperty("MIN_SUP"));
            minUtilWindow = Double.parseDouble(p.getProperty("MIN_UTIL"));
            maxRegBatch = Integer.parseInt(p.getProperty("MAX_REG"));
            maxLength = Integer.parseInt(p.getProperty("MAX_LENGTH"));
            batchSize = Integer.parseInt(p.getProperty("BATCH_SIZE"));
            numBatchInWindow = Integer.parseInt(p.getProperty("NUM_BATCH_IN_WINDOW"));
            totalRuns = ExperimentConfig.intOr(p, "TOTAL_RUNS", 1);
            warmUpRuns = ExperimentConfig.intOr(p, "WARM_UP_RUNS", 0);

            minSupBatch = Math.max(1, minSupWindow / numBatchInWindow);
            minUtilBatch = minUtilWindow / numBatchInWindow;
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
                if (parts.length >= 3) {
                    int id = Integer.parseInt(parts[0].trim());
                    double iu = Double.parseDouble(parts[1].trim());
                    double eu = Double.parseDouble(parts[2].trim());
                    itemUtilityMap.put(id, iu * eu);
                } else if (parts.length == 2) {
                    int id = Integer.parseInt(parts[0].trim());
                    double util = Double.parseDouble(parts[1].trim());
                    itemUtilityMap.put(id, util);
                }
            }
        } catch (Exception e) {
            System.err.println("Loi doc file utility: " + path + " - " + e.getMessage());
        }
    }

    private void processDataStream(BufferedWriter bw, boolean isLastRun) throws IOException {
        List<Sequence> currentBatch = new ArrayList<>();
        int sidCounter = 1;
        int batchCount = 0;
        int startSidWindow = 1;

        try (BufferedReader br = new BufferedReader(new FileReader(this.datasetPath))) {
            String line;
            while ((line = br.readLine()) != null) {
                if (line.trim().isEmpty() || line.charAt(0) == '#' || line.charAt(0) == '@') continue;

                Sequence seq = parseSequenceFast(line, sidCounter++);
                if (seq != null) currentBatch.add(seq);

                if (currentBatch.size() == batchSize) {
                    batchCount++;
                    int batchEndSid = currentBatch.get(currentBatch.size() - 1).sid;

                    long sBatch = System.currentTimeMillis();

                    PatNode batchResultTree = mineBatchRHusp(currentBatch);
                    int[] pathKeys = new int[maxLength];

                    insertToDSRHUSTrie(batchResultTree, pathKeys, 0);

                    boolean isWindowFull = (batchCount >= numBatchInWindow);
                    Map<String, PatternResult> windowPatterns = new LinkedHashMap<>();

                    if (isWindowFull) {
                        mineAndSlideDSRHUS(streamRoot, pathKeys, 0, true, windowPatterns);
                    } else {
                        mineAndSlideDSRHUS(streamRoot, pathKeys, 0, false, null);
                    }

                    totalExecutionTime += (System.currentTimeMillis() - sBatch);
                    checkMemory();

                    if (isWindowFull) {
                        windowCount++;
                        totalPatternAcrossWindows += windowPatterns.size();

                        if (isLastRun && bw != null) {
                            bw.write("--- WINDOW " + windowCount + " (SID: "
                                    + startSidWindow + "-" + batchEndSid + ") ---\n");
                            for (PatternResult p : windowPatterns.values()) {
                                bw.write(p.toLine() + "\n");
                            }
                            bw.write("=> Found: " + windowPatterns.size() + " patterns.\n\n");
                        }
                        startSidWindow += batchSize;
                    }
                    currentBatch.clear();
                }
            }
        }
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

    private PatNode mineBatchRHusp(List<Sequence> batchSeqs) {
        MOMLLNode batchRoot = new MOMLLNode(-1);
        MOMLLNode tail = batchRoot;
        int startSid = batchSeqs.get(0).sid;
        int endSid = batchSeqs.get(batchSeqs.size() - 1).sid;

        for (Sequence seq : batchSeqs) {
            MOMLLNode curr = batchRoot;
            for (int isIdx = 0; isIdx < seq.itemsets.length; isIdx++) {
                int[] x = seq.itemsets[isIdx];
                double[] xUtils = seq.utilities[isIdx];
                boolean isFirst = true;
                for (int i = 0; i < x.length; i++) {
                    int itemId = x[i];
                    double util = xUtils[i];

                    MOMLLNode target = isFirst ? curr.getEChild(itemId) : curr.getIChild(itemId);
                    if (target != null) {
                        target.addSidUtil(seq.sid, util);
                    } else {
                        target = new MOMLLNode(itemId);
                        if (isFirst) { target.pe = curr; curr.putEChild(itemId, target); }
                        else { target.pi = curr; curr.putIChild(itemId, target); }
                        target.addSidUtil(seq.sid, util);
                        tail.next = target; tail = target;
                    }
                    curr = target; isFirst = false;
                }
            }
        }

        PatNode batchResultTree = new PatNode();
        MOMLLNode b = batchRoot.next;
        while (b != null) {
            backtrackBatch(b, EMPTY_INT_ARRAY, EMPTY_DOUBLE_ARRAY, 0, batchResultTree, 0, false, batchRoot);
            b = b.next;
        }

        filterBatchTree(batchResultTree, startSid, endSid);
        return batchResultTree;
    }

    private void backtrackBatch(MOMLLNode n, int[] accSids, double[] accUtils, int accSize,
                                PatNode currentPat, int len, boolean isIExt, MOMLLNode root) {
        if (len >= maxLength || n == root) return;

        if (backtrackSidsBuffer[len] == null || backtrackSidsBuffer[len].length < Math.max(accSize, n.size)) {
            int newSize = Math.max(Math.max(accSize, n.size), 200000);
            backtrackSidsBuffer[len] = new int[newSize];
            backtrackUtilsBuffer[len] = new double[newSize];
        }

        int[] nextSids = backtrackSidsBuffer[len];
        double[] nextUtils = backtrackUtilsBuffer[len];
        int nextSize = 0;

        if (accSize == 0) {
            int key = (n.itemId << 1) | (isIExt ? 1 : 0);
            PatNode nextPat = currentPat.getOrCreateChild(key);
            nextPat.addSidUtilsBulk(n.sids, n.utils, n.size);

            if (n.pi != null) backtrackBatch(n.pi, n.sids, n.utils, n.size, nextPat, len + 1, true, root);
            if (n.pe != null) backtrackBatch(n.pe, n.sids, n.utils, n.size, nextPat, len + 1, false, root);
        } else {
            int i = 0, j = 0;
            while (i < accSize && j < n.size) {
                if (accSids[i] == n.sids[j]) {
                    nextSids[nextSize] = accSids[i];
                    nextUtils[nextSize] = accUtils[i] + n.utils[j];
                    nextSize++; i++; j++;
                } else if (accSids[i] < n.sids[j]) i++; else j++;
            }

            if (nextSize > 0) {
                int key = (n.itemId << 1) | (isIExt ? 1 : 0);
                PatNode nextPat = currentPat.getOrCreateChild(key);
                nextPat.addSidUtilsBulk(nextSids, nextUtils, nextSize);

                if (n.pi != null) backtrackBatch(n.pi, nextSids, nextUtils, nextSize, nextPat, len + 1, true, root);
                if (n.pe != null) backtrackBatch(n.pe, nextSids, nextUtils, nextSize, nextPat, len + 1, false, root);
            }
        }

        if (n.pi != null) backtrackBatch(n.pi, accSids, accUtils, accSize, currentPat, len, isIExt, root);
        if (n.pe != null) backtrackBatch(n.pe, accSids, accUtils, accSize, currentPat, len, false, root);
    }

    private void filterBatchTree(PatNode node, int startSid, int endSid) {
        if (node.childCount > 0) {
            int aliveChildren = 0;
            for (int i = 0; i < node.childCount; i++) {
                PatNode child = node.childNodes[i];
                filterBatchTree(child, startSid, endSid);

                boolean isValid = false;
                int support = child.size;
                if (support >= minSupBatch) {
                    double utility = 0;
                    for (int j = 0; j < support; j++) utility += child.utils[j];
                    if (utility + 1e-5 >= minUtilBatch) {
                        int reg = calculateRegArray(child.sids, support, startSid, endSid);
                        if (reg <= maxRegBatch) {
                            child.batchTotalUtility = utility;
                            child.batchTotalSupport = support;
                            isValid = true;
                        }
                    }
                }

                if (isValid || child.childCount > 0) {
                    node.childKeys[aliveChildren] = node.childKeys[i];
                    node.childNodes[aliveChildren] = child;
                    aliveChildren++;
                }
            }
            node.childCount = aliveChildren;
        }
    }

    private void insertToDSRHUSTrie(PatNode batchNode, int[] pathKeys, int depth) {
        if (depth > 0 && batchNode.batchTotalUtility > 0) {
            DSRHUSNode curr = streamRoot;
            for (int i = 0; i < depth; i++) {
                curr = curr.getOrCreateChild(pathKeys[i]);
            }
            int lastIdx = numBatchInWindow - 1;
            curr.utilityArray[lastIdx] = batchNode.batchTotalUtility;
            curr.supportArray[lastIdx] = batchNode.batchTotalSupport;
        }
        for (int i = 0; i < batchNode.childCount; i++) {
            pathKeys[depth] = batchNode.childKeys[i];
            insertToDSRHUSTrie(batchNode.childNodes[i], pathKeys, depth + 1);
        }
    }

    private boolean mineAndSlideDSRHUS(DSRHUSNode node, int[] pathKeys, int depth,
                                       boolean isWindowFull, Map<String, PatternResult> results) {
        if (depth > 0 && isWindowFull) {
            boolean isRegularInStream = true;
            double globalUtil = 0;
            int globalSup = 0;

            for (int i = 0; i < numBatchInWindow; i++) {
                if (node.utilityArray[i] == 0) isRegularInStream = false;
                globalUtil += node.utilityArray[i];
                globalSup += node.supportArray[i];
            }

            if (isRegularInStream && globalUtil + 1e-5 >= minUtilWindow && globalSup >= minSupWindow) {
                String pStr = buildPatternString(pathKeys, depth);
                results.put(pStr, new PatternResult(pStr, globalUtil, globalSup, maxRegBatch));
            }
        }

        boolean hasFuturePotential = false;
        for (int i = 0; i < numBatchInWindow - 1; i++) {
            node.utilityArray[i] = node.utilityArray[i + 1];
            node.supportArray[i] = node.supportArray[i + 1];
            if (node.utilityArray[i] > 0) hasFuturePotential = true;
        }
        int lastIdx = numBatchInWindow - 1;
        node.utilityArray[lastIdx] = 0;
        node.supportArray[lastIdx] = 0;

        int aliveChildren = 0;
        for (int i = 0; i < node.childCount; i++) {
            pathKeys[depth] = node.children[i].key;
            boolean childAlive = mineAndSlideDSRHUS(node.children[i], pathKeys, depth + 1, isWindowFull, results);
            if (childAlive) {
                node.children[aliveChildren++] = node.children[i];
            }
        }
        node.childCount = aliveChildren;

        return hasFuturePotential || aliveChildren > 0;
    }

    private String buildPatternString(int[] pathKeys, int depth) {
        StringBuilder sb = new StringBuilder("<");
        for (int i = depth - 1; i >= 0; i--) {
            int key = pathKeys[i];
            int item = key >> 1;
            if (i == depth - 1) sb.append("(").append(item);
            else {
                boolean isIExt = (pathKeys[i + 1] & 1) == 1;
                if (isIExt) sb.append(",").append(item); else sb.append(")(").append(item);
            }
            if (i == 0) sb.append(")");
        }
        return sb.append(">").toString();
    }

    private int calculateRegArray(int[] sids, int size, int start, int end) {
        int max = sids[0] - start + 1;
        for (int i = 0; i < size - 1; i++) max = Math.max(max, sids[i + 1] - sids[i]);
        return Math.max(max, end - sids[size - 1] + 1);
    }

    private void checkMemory() {
        Runtime r = Runtime.getRuntime();
        double m = (r.totalMemory() - r.freeMemory()) / 1024.0 / 1024.0;
        if (m > maxMemory) maxMemory = m;
    }

    private void writeSummary(BufferedWriter bw, long avgTime, double finalMemory,
                              int finalPatternCount, int measuredRuns) throws IOException {
        bw.write("\n===================================================\n");
        bw.write("SUMMARY STATISTICS (Extended R-StreamHUSP)\n");
        bw.write("===================================================\n");
        bw.write("Dataset: " + datasetName + "\n");
        bw.write("MIN_SUP: " + minSupWindow + " (Global window threshold)\n");
        bw.write("MIN_UTIL: " + minUtilWindow + " (Global window threshold)\n");
        bw.write("MAX_REG: " + maxRegBatch + " (Local batch threshold)\n");
        bw.write("MAX_LENGTH: " + maxLength + "\n");
        bw.write("BATCH_SIZE: " + batchSize + "\n");
        bw.write("NUM_BATCH_IN_WINDOW: " + numBatchInWindow + "\n");
        bw.write("---------------------------------------------------\n");
        bw.write("Total Runs: " + totalRuns + " | Warm-up Runs: " + warmUpRuns
                + " | Measured: " + measuredRuns + "\n");
        bw.write("Average Runtime: " + avgTime + " ms\n");
        bw.write("Peak Memory: " + String.format("%.2f", finalMemory) + " MB\n");
        bw.write("Total Patterns: " + finalPatternCount + "\n");
        bw.write("===================================================\n");
    }

    final class DSRHUSNode {
        int key;
        double[] utilityArray = new double[numBatchInWindow];
        int[] supportArray = new int[numBatchInWindow];
        DSRHUSNode[] children = new DSRHUSNode[2];
        int childCount = 0;

        DSRHUSNode getOrCreateChild(int childKey) {
            for (int i = 0; i < childCount; i++) if (children[i].key == childKey) return children[i];
            if (childCount == children.length) children = Arrays.copyOf(children, childCount * 2);
            DSRHUSNode node = new DSRHUSNode();
            node.key = childKey;
            children[childCount++] = node;
            return node;
        }
    }

    final class PatNode {
        int[] sids = null; double[] utils = null; int size = 0; int capacity = 0;
        int[] childKeys = null; PatNode[] childNodes = null; int childCount = 0;
        double batchTotalUtility = 0; int batchTotalSupport = 0;

        void addSidUtilsBulk(int[] nSids, double[] nUtils, int nSize) {
            if (nSize == 0) return;
            if (size == 0) {
                int cap = Math.max(nSize, 8);
                if (sids == null || capacity < cap) {
                    sids = new int[cap]; utils = new double[cap]; capacity = cap;
                }
                System.arraycopy(nSids, 0, sids, 0, nSize);
                System.arraycopy(nUtils, 0, utils, 0, nSize);
                size = nSize;
                return;
            }

            int maxMerged = size + nSize;
            if (maxMerged > mergeSidsBuffer.length) {
                int newLen = Math.max(maxMerged, mergeSidsBuffer.length * 2);
                mergeSidsBuffer = Arrays.copyOf(mergeSidsBuffer, newLen);
                mergeUtilsBuffer = Arrays.copyOf(mergeUtilsBuffer, newLen);
            }

            int i = 0, j = 0, k = 0;
            while (i < size && j < nSize) {
                if (sids[i] == nSids[j]) {
                    mergeSidsBuffer[k] = sids[i]; mergeUtilsBuffer[k] = Math.max(utils[i], nUtils[j]);
                    i++; j++; k++;
                } else if (sids[i] < nSids[j]) {
                    mergeSidsBuffer[k] = sids[i]; mergeUtilsBuffer[k] = utils[i]; i++; k++;
                } else {
                    mergeSidsBuffer[k] = nSids[j]; mergeUtilsBuffer[k] = nUtils[j]; j++; k++;
                }
            }
            while (i < size) { mergeSidsBuffer[k] = sids[i]; mergeUtilsBuffer[k] = utils[i]; i++; k++; }
            while (j < nSize) { mergeSidsBuffer[k] = nSids[j]; mergeUtilsBuffer[k] = nUtils[j]; j++; k++; }

            if (k > capacity) {
                capacity = Math.max(k, capacity * 2);
                sids = new int[capacity]; utils = new double[capacity];
            }
            System.arraycopy(mergeSidsBuffer, 0, sids, 0, k);
            System.arraycopy(mergeUtilsBuffer, 0, utils, 0, k);
            size = k;
        }

        PatNode getOrCreateChild(int key) {
            if (childKeys == null) { childKeys = new int[2]; childNodes = new PatNode[2]; }
            for (int i = 0; i < childCount; i++) if (childKeys[i] == key) return childNodes[i];
            if (childCount == childKeys.length) {
                childKeys = Arrays.copyOf(childKeys, childCount * 2);
                childNodes = Arrays.copyOf(childNodes, childCount * 2);
            }
            PatNode node = new PatNode();
            childKeys[childCount] = key;
            childNodes[childCount++] = node;
            return node;
        }
    }

    final class MOMLLNode {
        int itemId; int[] sids = null; double[] utils = null; int size = 0;
        int[] iKeys = null; MOMLLNode[] iVals = null; int iSize = 0;
        int[] eKeys = null; MOMLLNode[] eVals = null; int eSize = 0;
        MOMLLNode pi, pe, next;

        MOMLLNode(int id) { this.itemId = id; }

        void putIChild(int id, MOMLLNode child) {
            if (iKeys == null) { iKeys = new int[2]; iVals = new MOMLLNode[2]; }
            if (iSize == iKeys.length) {
                iKeys = Arrays.copyOf(iKeys, iSize * 2);
                iVals = Arrays.copyOf(iVals, iSize * 2);
            }
            iKeys[iSize] = id; iVals[iSize] = child; iSize++;
        }
        MOMLLNode getIChild(int id) {
            for (int k = 0; k < iSize; k++) if (iKeys[k] == id) return iVals[k];
            return null;
        }
        void putEChild(int id, MOMLLNode child) {
            if (eKeys == null) { eKeys = new int[2]; eVals = new MOMLLNode[2]; }
            if (eSize == eKeys.length) {
                eKeys = Arrays.copyOf(eKeys, eSize * 2);
                eVals = Arrays.copyOf(eVals, eSize * 2);
            }
            eKeys[eSize] = id; eVals[eSize] = child; eSize++;
        }
        MOMLLNode getEChild(int id) {
            for (int k = 0; k < eSize; k++) if (eKeys[k] == id) return eVals[k];
            return null;
        }
        void addSidUtil(int sid, double util) {
            if (sids == null) { sids = new int[2]; utils = new double[2]; }
            if (size > 0 && sids[size - 1] == sid) {
                utils[size - 1] = Math.max(utils[size - 1], util);
                return;
            }
            if (size == sids.length) {
                sids = Arrays.copyOf(sids, size * 2);
                utils = Arrays.copyOf(utils, size * 2);
            }
            sids[size] = sid; utils[size] = util; size++;
        }
    }

    static final class Sequence {
        final int sid; int[][] itemsets; double[][] utilities;
        Sequence(int id) { this.sid = id; }
    }

    static final class PatternResult {
        final String patternStr; final double utility; final int support, regularity;
        PatternResult(String p, double u, int s, int r) {
            this.patternStr = p; this.utility = u; this.support = s; this.regularity = r;
        }
        String toLine() {
            return patternStr + " #UTIL: " + utility + " #SUP: " + support + " #REG_BATCH: " + regularity;
        }
    }
}
