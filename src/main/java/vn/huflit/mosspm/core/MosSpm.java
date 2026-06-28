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
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Queue;

/**
 * Thuat toan MOS-SPM (Multi-Objective Stream Sequential Pattern Mining).
 *
 * <p>Tim cac mau tuan tu dap ung dong thoi ba dieu kien tren cua so truot:
 * ho tro (support), huu ich (utility) va do thuong xuyen (regularity).
 * Cau truc MOMLL (Multi-Order Memory Linked List) cho phep mo rong I/E theo
 * the hoach gom cum item va doi xoi nhe.
 */
public class MosSpm {

    private static final Comparator<Item> ITEM_BY_ID = Comparator.comparingInt(item -> item.id);

    private String datasetName, datasetPath, utilityPath;
    private double minSup, minUtil;
    private int maxReg, maxLength, batchSize, numBatchInWindow;
    private int totalRuns = 1, warmUpRuns = 0;

    private long totalExecutionTime = 0;
    private double maxMemory = 0;
    private int totalPatternAcrossWindows = 0, windowCount = 0;

    private LLNode root;
    private LLNode tailNode;

    private Map<Integer, Double> itemUtilityMap = new HashMap<>();
    private Map<String, PatternResult> currentWindowCandidates = new LinkedHashMap<>();

    // Bo dem dung lai giua cac lan goi (giam cap phat tam thoi).
    private int[] utilityMarker = new int[200000];
    private double[] utilityBuffer = new double[200000];
    private int[] distinctSidsBuffer = new int[200000];
    private int currentMarker = 0;

    private int[] mergeSidsBuffer = new int[200000];
    private double[] mergeUtilsBuffer = new double[200000];

    private int[][] backtrackSidsBuffer = new int[100][];
    private double[][] backtrackUtilsBuffer = new double[100][];

    private int[] bpsItems = new int[100];
    private boolean[] bpsIsNewItemset = new boolean[100];

    // Gom cum cac LLNode theo item id.
    private LLNode[] itemHeads = new LLNode[15000];
    private LLNode[] itemTails = new LLNode[15000];
    private int[] activeItems = new int[15000];
    private int activeItemCount = 0;

    // Pool cap phat lai PatNode trong tung lan duyet de tranh sinh nhieu rac.
    private PatNode[] patNodePool = new PatNode[100000];
    private int patNodePoolIdx = 0;

    /**
     * Chay thuat toan voi mot file cau hinh cu the. Su dung khi goi tu ham main hoac thuc nghiem.
     */
    public static void main(String[] args) throws IOException {
        String cfg = args.length > 0 ? args[0] : "configs/sign.properties";
        new MosSpm().runAlgorithm(cfg);
    }

    private PatNode allocatePatNode() {
        if (patNodePoolIdx >= patNodePool.length) {
            int oldLen = patNodePool.length;
            patNodePool = Arrays.copyOf(patNodePool, oldLen * 2);
        }
        PatNode n = patNodePool[patNodePoolIdx++];
        if (n == null) {
            n = new PatNode();
            patNodePool[patNodePoolIdx - 1] = n;
        }
        n.size = 0;
        n.childCount = 0;
        return n;
    }

    public void runAlgorithm(String configFilePath) throws IOException {
        if (!loadConfig(configFilePath)) return;

        Properties props = ExperimentConfig.load(configFilePath);
        Path outDir = ExperimentConfig.outputDir(props);
        String outputFileName = outDir.resolve("mos_spm_" + this.datasetName + ".txt").toString();

        loadExternalUtilities(this.utilityPath);

        long sumTimeAfterWarmUp = 0;
        double peakMemoryAfterWarmUp = 0;
        int finalPatternCount = 0;

        System.out.println("Bat dau MOS-SPM | Dataset: " + datasetName
                + " | Total runs: " + totalRuns + " | Warm-up: " + warmUpRuns);

        for (int run = 1; run <= totalRuns; run++) {
            boolean isLastRun = (run == totalRuns);
            boolean isMeasured = (run > warmUpRuns);

            root = new LLNode(-1);
            tailNode = root;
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

    private void ensureUtilityBuffer(int sid) {
        if (sid >= utilityMarker.length) {
            int newLen = Math.max(sid + 1, utilityMarker.length * 2);
            utilityMarker = Arrays.copyOf(utilityMarker, newLen);
            utilityBuffer = Arrays.copyOf(utilityBuffer, newLen);
            distinctSidsBuffer = Arrays.copyOf(distinctSidsBuffer, newLen);
        }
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
            batchSize = Integer.parseInt(p.getProperty("BATCH_SIZE"));
            numBatchInWindow = Integer.parseInt(p.getProperty("NUM_BATCH_IN_WINDOW"));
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
        Queue<List<Integer>> slidingWindowSids = new LinkedList<>();
        List<Integer> currentBatchSids = new ArrayList<>();
        int sidCounter = 1;

        try (BufferedReader br = new BufferedReader(new FileReader(this.datasetPath))) {
            String line;
            while ((line = br.readLine()) != null) {
                if (line.trim().isEmpty() || line.charAt(0) == '#' || line.charAt(0) == '@') continue;

                Sequence seq = parseSequenceFast(line, sidCounter);
                if (seq != null) {
                    sidCounter++;
                    currentBatchSids.add(seq.sid);
                    momllBuild(seq, seq.sid, root);
                }

                if (currentBatchSids.size() == batchSize) {
                    slidingWindowSids.add(new ArrayList<>(currentBatchSids));
                    if (slidingWindowSids.size() == numBatchInWindow) {
                        int start = slidingWindowSids.peek().get(0);
                        int end = currentBatchSids.get(currentBatchSids.size() - 1);

                        long sBatch = System.currentTimeMillis();
                        findPatternAndMine(start, end);
                        totalExecutionTime += (System.currentTimeMillis() - sBatch);
                        checkMemory();

                        if (isLastRun && bw != null) {
                            windowCount++;
                            bw.write("--- WINDOW " + windowCount + " (SID: " + start + "-" + end + ") ---\n");
                            for (PatternResult p : currentWindowCandidates.values()) {
                                bw.write(p.toLine() + "\n");
                            }
                            bw.write("=> Found: " + currentWindowCandidates.size() + " patterns.\n\n");
                        }

                        totalPatternAcrossWindows += currentWindowCandidates.size();
                        long sSlide = System.currentTimeMillis();
                        slidingWindowUpdate(slidingWindowSids.poll());
                        totalExecutionTime += (System.currentTimeMillis() - sSlide);
                    }
                    currentBatchSids.clear();
                }
            }

            // Xu ly phan du khong day mot lo neu cua so chua day.
            if (!currentBatchSids.isEmpty()) {
                slidingWindowSids.add(new ArrayList<>(currentBatchSids));
                int start = slidingWindowSids.peek().get(0);
                int end = currentBatchSids.get(currentBatchSids.size() - 1);

                long sBatch = System.currentTimeMillis();
                findPatternAndMine(start, end);
                totalExecutionTime += (System.currentTimeMillis() - sBatch);
                checkMemory();

                if (isLastRun && bw != null) {
                    windowCount++;
                    bw.write("--- WINDOW " + windowCount + " (SID: " + start + "-" + end + ") ---\n");
                    for (PatternResult p : currentWindowCandidates.values()) bw.write(p.toLine() + "\n");
                    bw.write("=> Found: " + currentWindowCandidates.size() + " patterns.\n\n");
                }
                totalPatternAcrossWindows += currentWindowCandidates.size();
            }
        }
    }

    /** Parse mot dong SPMF thanh Sequence. Tra ve null neu chuoi trong. */
    private Sequence parseSequenceFast(String line, int sid) {
        Sequence seq = new Sequence(sid);
        List<Item> currentIs = new ArrayList<>();
        int len = line.length();
        int i = 0;

        while (i < len) {
            while (i < len && line.charAt(i) == ' ') i++;
            if (i >= len) break;

            boolean isNegative = false;
            if (line.charAt(i) == '-') {
                isNegative = true;
                i++;
            }

            int val = 0;
            while (i < len && line.charAt(i) >= '0' && line.charAt(i) <= '9') {
                val = val * 10 + (line.charAt(i) - '0');
                i++;
            }

            while (i < len && line.charAt(i) != ' ') i++;

            if (isNegative) {
                if (val == 1) {
                    if (!currentIs.isEmpty()) {
                        currentIs.sort(ITEM_BY_ID);
                        seq.addItemset(currentIs);
                        currentIs = new ArrayList<>();
                    }
                } else if (val == 2) {
                    break;
                }
            } else {
                double finalUtility = itemUtilityMap.getOrDefault(val, 0.0);
                currentIs.add(new Item(val, finalUtility));
            }
        }
        return seq.itemsets.isEmpty() ? null : seq;
    }

    /** Chen tat ca item cua chuoi vao MOMLL. */
    private void momllBuild(Sequence s, int sid, LLNode r) {
        LLNode curr = r;
        for (List<Item> x : s.itemsets) {
            boolean isFirstInItemset = true;
            for (Item it : x) {
                LLNode next = addNode(curr, sid, it.id, isFirstInItemset, it.utility);
                curr = next;
                isFirstInItemset = false;
            }
        }
    }

    private LLNode addNode(LLNode node, int sid, int itemId, boolean isFirst, double util) {
        LLNode target = isFirst ? node.getEChild(itemId) : node.getIChild(itemId);

        if (target != null) {
            target.addSidUtil(sid, util);
        } else {
            target = new LLNode(itemId);
            if (isFirst) { target.pe = node; node.putEChild(itemId, target); }
            else { target.pi = node; node.putIChild(itemId, target); }
            target.addSidUtil(sid, util);
            tailNode.next = target;
            tailNode = target;
        }
        return target;
    }

    /** Tim toan bo mau co do dai 1..maxLength tren cua so hien tai. */
    private void findPatternAndMine(int start, int end) {
        currentWindowCandidates.clear();

        // Gom cum LLNode theo item id de duyet tuan tu.
        LLNode curr = root.next;
        while (curr != null) {
            int id = curr.itemId;
            if (id >= itemHeads.length) {
                int newLen = Math.max(id + 1, itemHeads.length * 2);
                itemHeads = Arrays.copyOf(itemHeads, newLen);
                itemTails = Arrays.copyOf(itemTails, newLen);
            }
            if (itemHeads[id] == null) {
                itemHeads[id] = curr;
                itemTails[id] = curr;
                if (activeItemCount >= activeItems.length)
                    activeItems = Arrays.copyOf(activeItems, activeItems.length * 2);
                activeItems[activeItemCount++] = id;
            } else {
                itemTails[id].nextSameItem = curr;
                itemTails[id] = curr;
            }
            curr = curr.next;
        }

        int[] pathKeys = new int[maxLength];

        for (int idx = 0; idx < activeItemCount; idx++) {
            // Reset pool ve dau danh sach o moi item de tai su dung bo nho.
            patNodePoolIdx = 0;
            PatNode localPatternRoot = allocatePatNode();

            int itemId = activeItems[idx];
            LLNode headNode = itemHeads[itemId];

            int key = (itemId << 1);
            PatNode itemPat = localPatternRoot.getOrCreateChild(key);

            currentMarker++;
            int totalSids = 0;

            LLNode n = headNode;
            while (n != null) {
                for (int i = 0; i < n.size; i++) {
                    int sid = n.sids[i];
                    ensureUtilityBuffer(sid);
                    if (utilityMarker[sid] != currentMarker) {
                        utilityMarker[sid] = currentMarker;
                        utilityBuffer[sid] = n.utils[i];
                        distinctSidsBuffer[totalSids++] = sid;
                    } else {
                        utilityBuffer[sid] = Math.max(utilityBuffer[sid], n.utils[i]);
                    }
                }
                n = n.nextSameItem;
            }

            Arrays.sort(distinctSidsBuffer, 0, totalSids);
            itemPat.ensureCapacity(totalSids);
            for (int i = 0; i < totalSids; i++) {
                int sid = distinctSidsBuffer[i];
                itemPat.sids[i] = sid;
                itemPat.utils[i] = utilityBuffer[sid];
            }
            itemPat.size = totalSids;

            // De quy mo rong cho L > 1, bao gom ca duong skip giu nguyen item hien tai.
            if (totalSids >= minSup && maxLength > 1) {
                n = headNode;
                while (n != null) {
                    if (n.pi != null) backtrackTravel(n.pi, n.sids, n.utils, n.size, itemPat, 1, true);
                    if (n.pe != null) backtrackTravel(n.pe, n.sids, n.utils, n.size, itemPat, 1, false);
                    n = n.nextSameItem;
                }
            }

            itemHeads[itemId] = null;
            itemTails[itemId] = null;

            dfsPatternTree(localPatternRoot, pathKeys, 0, start, end);
        }
        activeItemCount = 0;
    }

    private void backtrackTravel(LLNode n, int[] accSids, double[] accUtils, int accSize,
                                 PatNode currentPat, int len, boolean isIExt) {
        if (len >= maxLength || n == root) return;

        if (backtrackSidsBuffer[len] == null || backtrackSidsBuffer[len].length < Math.max(accSize, n.size)) {
            int newSize = Math.max(Math.max(accSize, n.size), 200000);
            backtrackSidsBuffer[len] = new int[newSize];
            backtrackUtilsBuffer[len] = new double[newSize];
        }

        int[] nextSids = backtrackSidsBuffer[len];
        double[] nextUtils = backtrackUtilsBuffer[len];
        int nextSize = 0;

        int i = 0, j = 0;
        while (i < accSize && j < n.size) {
            if (accSids[i] == n.sids[j]) {
                nextSids[nextSize] = accSids[i];
                nextUtils[nextSize] = accUtils[i] + n.utils[j];
                nextSize++; i++; j++;
            } else if (accSids[i] < n.sids[j]) i++; else j++;
        }

        // Nhanh "match": them item n vao mau hien tai.
        if (nextSize > 0) {
            int key = (n.itemId << 1) | (isIExt ? 1 : 0);
            PatNode nextPat = currentPat.getOrCreateChild(key);
            nextPat.addSidUtilsBulk(nextSids, nextUtils, nextSize);

            if (n.pi != null) backtrackTravel(n.pi, nextSids, nextUtils, nextSize, nextPat, len + 1, true);
            if (n.pe != null) backtrackTravel(n.pe, nextSids, nextUtils, nextSize, nextPat, len + 1, false);
        }

        // Nhanh "skip": giu nguyen mau, tiep tuc di nguoc len cay.
        if (len > 0) {
            if (n.pi != null) backtrackTravel(n.pi, accSids, accUtils, accSize, currentPat, len, isIExt);
            if (n.pe != null) backtrackTravel(n.pe, accSids, accUtils, accSize, currentPat, len, false);
        }
    }

    private void dfsPatternTree(PatNode node, int[] pathKeys, int depth, int start, int end) {
        if (depth > 0) {
            if (node.size < minSup) return;

            double utility = 0;
            for (int i = 0; i < node.size; i++) utility += node.utils[i];

            // Bu sai so cong don dau cham dong khi so sanh voi nguong.
            if (utility + 1e-5 >= minUtil) {
                int reg = calculateRegArray(node.sids, node.size, start, end);
                if (reg <= maxReg) {
                    String pStr = buildPatternString(pathKeys, depth);
                    currentWindowCandidates.put(pStr, new PatternResult(pStr, utility, node.size, reg));
                }
            }
        }

        if (node.childCount > 0) {
            for (int i = 0; i < node.childCount; i++) {
                pathKeys[depth] = node.childKeys[i];
                dfsPatternTree(node.childNodes[i], pathKeys, depth + 1, start, end);
            }
        }
    }

    private int calculateRegArray(int[] sids, int size, int start, int end) {
        int max = sids[0] - start + 1;
        for (int i = 0; i < size - 1; i++) {
            max = Math.max(max, sids[i + 1] - sids[i]);
        }
        return Math.max(max, end - sids[size - 1] + 1);
    }

    private String buildPatternString(int[] pathKeys, int depth) {
        if (depth > bpsItems.length) {
            bpsItems = new int[depth];
            bpsIsNewItemset = new boolean[depth];
        }

        for (int i = depth - 1; i >= 0; i--) {
            int pos = depth - 1 - i;
            bpsItems[pos] = pathKeys[i] >> 1;
            if (i == depth - 1) {
                bpsIsNewItemset[0] = true;
            } else {
                bpsIsNewItemset[pos] = (pathKeys[i + 1] & 1) != 1;
            }
        }

        StringBuilder sb = new StringBuilder("<");
        for (int i = 0; i < depth; i++) {
            if (bpsIsNewItemset[i]) {
                if (i > 0) sb.append("; ");
                int end = i + 1;
                while (end < depth && !bpsIsNewItemset[end]) end++;
                if (end - i > 1) sb.append("(");
            } else {
                sb.append(",");
            }
            sb.append(bpsItems[i]);
            if (i == depth - 1 || bpsIsNewItemset[i + 1]) {
                int s = i;
                while (s > 0 && !bpsIsNewItemset[s]) s--;
                if (i - s >= 1) sb.append(")");
            }
        }
        return sb.append(">").toString();
    }

    /** Truot cua so: bo nhung sid het han khoi MOMLL. */
    private void slidingWindowUpdate(List<Integer> expiredSids) {
        int[] expArr = new int[expiredSids.size()];
        for (int i = 0; i < expArr.length; i++) expArr[i] = expiredSids.get(i);

        LLNode prev = root;
        LLNode n = root.next;
        while (n != null) {
            n.removeSids(expArr, expArr.length);
            if (n.size == 0) {
                if (n.pi != null) n.pi.removeIChild(n.itemId);
                if (n.pe != null) n.pe.removeEChild(n.itemId);
                prev.next = n.next;
                if (n == tailNode) tailNode = prev;
            } else {
                prev = n;
            }
            n = prev.next;
        }
    }

    private void writeSummary(BufferedWriter bw, long avgTime, double finalMemory,
                              int finalPatternCount, int measuredRuns) throws IOException {
        bw.write("\n===================================================\n");
        bw.write("SUMMARY STATISTICS (MOS-SPM)\n");
        bw.write("===================================================\n");
        bw.write("Dataset: " + datasetName + "\n");
        bw.write("MIN_SUP: " + minSup + "\n");
        bw.write("MIN_UTIL: " + minUtil + "\n");
        bw.write("MAX_REG: " + maxReg + "\n");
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

    private void checkMemory() {
        Runtime r = Runtime.getRuntime();
        double m = (r.totalMemory() - r.freeMemory()) / 1024.0 / 1024.0;
        if (m > maxMemory) maxMemory = m;
    }

    /** Nut cua cay mau (compact trie). */
    final class PatNode {
        int[] sids = new int[8];
        double[] utils = new double[8];
        int size = 0;
        int[] childKeys = new int[2];
        PatNode[] childNodes = new PatNode[2];
        int childCount = 0;

        void ensureCapacity(int cap) {
            if (sids.length < cap) {
                int newCap = Math.max(cap, sids.length * 2);
                int[] newSids = new int[newCap];
                double[] newUtils = new double[newCap];
                if (size > 0) {
                    System.arraycopy(sids, 0, newSids, 0, size);
                    System.arraycopy(utils, 0, newUtils, 0, size);
                }
                sids = newSids;
                utils = newUtils;
            }
        }

        void addSidUtilsBulk(int[] newSids, double[] newUtils, int newSize) {
            if (newSize == 0) return;

            if (size == 0) {
                ensureCapacity(newSize);
                System.arraycopy(newSids, 0, sids, 0, newSize);
                System.arraycopy(newUtils, 0, utils, 0, newSize);
                size = newSize;
                return;
            }

            int maxMerged = size + newSize;
            if (maxMerged > mergeSidsBuffer.length) {
                int newLen = Math.max(maxMerged, mergeSidsBuffer.length * 2);
                mergeSidsBuffer = Arrays.copyOf(mergeSidsBuffer, newLen);
                mergeUtilsBuffer = Arrays.copyOf(mergeUtilsBuffer, newLen);
            }

            int i = 0, j = 0, k = 0;
            while (i < size && j < newSize) {
                if (sids[i] == newSids[j]) {
                    mergeSidsBuffer[k] = sids[i];
                    mergeUtilsBuffer[k] = Math.max(utils[i], newUtils[j]);
                    i++; j++; k++;
                } else if (sids[i] < newSids[j]) {
                    mergeSidsBuffer[k] = sids[i];
                    mergeUtilsBuffer[k] = utils[i];
                    i++; k++;
                } else {
                    mergeSidsBuffer[k] = newSids[j];
                    mergeUtilsBuffer[k] = newUtils[j];
                    j++; k++;
                }
            }
            while (i < size) { mergeSidsBuffer[k] = sids[i]; mergeUtilsBuffer[k] = utils[i]; i++; k++; }
            while (j < newSize) { mergeSidsBuffer[k] = newSids[j]; mergeUtilsBuffer[k] = newUtils[j]; j++; k++; }

            ensureCapacity(k);
            System.arraycopy(mergeSidsBuffer, 0, sids, 0, k);
            System.arraycopy(mergeUtilsBuffer, 0, utils, 0, k);
            size = k;
        }

        PatNode getOrCreateChild(int key) {
            for (int i = 0; i < childCount; i++) if (childKeys[i] == key) return childNodes[i];
            if (childCount == childKeys.length) {
                childKeys = Arrays.copyOf(childKeys, childCount * 2);
                childNodes = Arrays.copyOf(childNodes, childCount * 2);
            }
            PatNode newNode = allocatePatNode();
            childKeys[childCount] = key;
            childNodes[childCount] = newNode;
            childCount++;
            return newNode;
        }
    }

    /** Nut MOMLL: luu item id, danh sach sid kem utility, cac con I/E. */
    final class LLNode {
        int itemId;
        int[] sids = null;
        double[] utils = null;
        int size = 0;

        int[] iKeys = null; LLNode[] iVals = null; int iSize = 0;
        int[] eKeys = null; LLNode[] eVals = null; int eSize = 0;

        LLNode pi, pe, next;
        LLNode nextSameItem;

        LLNode(int id) { this.itemId = id; }

        LLNode getIChild(int id) {
            for (int k = 0; k < iSize; k++) if (iKeys[k] == id) return iVals[k];
            return null;
        }

        void putIChild(int id, LLNode child) {
            if (iKeys == null) { iKeys = new int[2]; iVals = new LLNode[2]; }
            if (iSize == iKeys.length) {
                iKeys = Arrays.copyOf(iKeys, iSize * 2);
                iVals = Arrays.copyOf(iVals, iSize * 2);
            }
            iKeys[iSize] = id; iVals[iSize] = child; iSize++;
        }

        void removeIChild(int id) {
            for (int k = 0; k < iSize; k++) {
                if (iKeys[k] == id) {
                    iKeys[k] = iKeys[iSize - 1];
                    iVals[k] = iVals[iSize - 1];
                    iVals[iSize - 1] = null;
                    iSize--; break;
                }
            }
        }

        LLNode getEChild(int id) {
            for (int k = 0; k < eSize; k++) if (eKeys[k] == id) return eVals[k];
            return null;
        }

        void putEChild(int id, LLNode child) {
            if (eKeys == null) { eKeys = new int[2]; eVals = new LLNode[2]; }
            if (eSize == eKeys.length) {
                eKeys = Arrays.copyOf(eKeys, eSize * 2);
                eVals = Arrays.copyOf(eVals, eSize * 2);
            }
            eKeys[eSize] = id; eVals[eSize] = child; eSize++;
        }

        void removeEChild(int id) {
            for (int k = 0; k < eSize; k++) {
                if (eKeys[k] == id) {
                    eKeys[k] = eKeys[eSize - 1];
                    eVals[k] = eVals[eSize - 1];
                    eVals[eSize - 1] = null;
                    eSize--; break;
                }
            }
        }

        void addSidUtil(int sid, double util) {
            if (sids == null) {
                sids = new int[2];
                utils = new double[2];
            }
            if (size > 0 && sids[size - 1] == sid) {
                utils[size - 1] = Math.max(utils[size - 1], util);
                return;
            }
            if (size == sids.length) {
                sids = Arrays.copyOf(sids, size * 2);
                utils = Arrays.copyOf(utils, size * 2);
            }
            sids[size] = sid;
            utils[size] = util;
            size++;
        }

        void removeSids(int[] expArr, int expSize) {
            if (size == 0 || sids == null || expSize == 0) return;
            int newSize = 0, j = 0;
            for (int i = 0; i < size; i++) {
                while (j < expSize && expArr[j] < sids[i]) j++;
                if (j < expSize && expArr[j] == sids[i]) {
                    j++;
                } else {
                    sids[newSize] = sids[i];
                    utils[newSize] = utils[i];
                    newSize++;
                }
            }
            size = newSize;
        }
    }

    static final class Item {
        final int id;
        final double utility;
        Item(int id, double u) { this.id = id; this.utility = u; }
    }

    static final class Sequence {
        final int sid;
        final List<List<Item>> itemsets = new ArrayList<>();
        Sequence(int id) { this.sid = id; }
        void addItemset(List<Item> is) { itemsets.add(is); }
    }

    static final class PatternResult {
        final String patternStr;
        final double utility;
        final int support, regularity;

        PatternResult(String p, double u, int s, int r) {
            this.patternStr = p; this.utility = u; this.support = s; this.regularity = r;
        }

        String toLine() {
            return patternStr + " #UTIL: " + utility + " #SUP: " + support + " #REG: " + regularity;
        }
    }
}
