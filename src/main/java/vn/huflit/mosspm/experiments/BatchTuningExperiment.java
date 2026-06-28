package vn.huflit.mosspm.experiments;

import vn.huflit.mosspm.common.ExperimentConfig;
import vn.huflit.mosspm.core.MosSpm;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Properties;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Thuc nghiem 4: Khao sat anh huong cua kich thuoc lo va so luong lo trong cua so
 * len thoi gian va so luong mau (chi MOS-SPM).
 */
public final class BatchTuningExperiment {

    private static final String[] DATASETS = {"sign", "bms1", "bible", "leviathan"};

    public static void main(String[] args) throws IOException {
        new BatchTuningExperiment().run();
    }

    public void run() throws IOException {
        Path outDir = ExperimentConfig.outputDir(new Properties());
        String timestamp = new SimpleDateFormat("yyyyMMdd_HHmmss").format(new Date());
        Path tempCfg = outDir.resolve("__tmp_batch_tuning.properties");
        Path summary = outDir.resolve("experiment_batch_tuning_" + timestamp + ".txt");

        System.out.println("=======================================================================");
        System.out.println("THUC NGHIEM 4: ANH HUONG CUA KICH THUOC VA SO LUONG LO (MOS-SPM)");
        System.out.println("=======================================================================\n");

        Map<String, Map<Integer, Long>> byBatchSize = new LinkedHashMap<>();
        Map<String, Map<Integer, Metrics>> byNumBatch = new LinkedHashMap<>();

        System.out.println(">>> Phan 1: VARYING BATCH_SIZE <<<");
        for (String dataset : DATASETS) {
            byBatchSize.put(dataset, new LinkedHashMap<>());
            int[] varyingBatchSizes = getVaryingBatchSizes(dataset);
            int fixedNumBatch = 3;

            for (int batchSize : varyingBatchSizes) {
                System.out.print("  - [" + dataset.toUpperCase()
                        + "] BATCH_SIZE = " + batchSize + " | Running MOS-SPM... ");
                writeStreamConfig(tempCfg, dataset, batchSize, fixedNumBatch);

                Path fileMos = outDir.resolve("mos_spm_" + dataset + ".txt");
                Files.deleteIfExists(fileMos);
                new MosSpm().runAlgorithm(tempCfg.toString());

                Metrics m = extractMetrics(fileMos);
                byBatchSize.get(dataset).put(batchSize, m.runtime);
                System.out.println("Time: " + m.runtime + " ms");
            }
        }
        System.out.println("-----------------------------------------------------------------------\n");

        System.out.println(">>> Phan 2: VARYING NUM_BATCH_IN_WINDOW <<<");
        for (String dataset : DATASETS) {
            byNumBatch.put(dataset, new LinkedHashMap<>());
            int[] varyingNumBatches = {2, 3, 4, 5, 6};
            int fixedBatchSize = getFixedBatchSize(dataset);

            for (int numBatches : varyingNumBatches) {
                System.out.print("  - [" + dataset.toUpperCase()
                        + "] NUM_BATCH = " + numBatches + " | Running MOS-SPM... ");
                writeStreamConfig(tempCfg, dataset, fixedBatchSize, numBatches);

                Path fileMos = outDir.resolve("mos_spm_" + dataset + ".txt");
                Files.deleteIfExists(fileMos);
                new MosSpm().runAlgorithm(tempCfg.toString());

                Metrics m = extractMetrics(fileMos);
                byNumBatch.get(dataset).put(numBatches, m);
                System.out.println("Time: " + m.runtime + " ms | Patterns: " + m.patterns);
            }
        }
        System.out.println("-----------------------------------------------------------------------\n");

        saveSummary(byBatchSize, byNumBatch, summary);
        System.out.println("Bao cao tong hop: " + summary);
        Files.deleteIfExists(tempCfg);
    }

    private void writeStreamConfig(Path tempCfg, String dataset, int batchSize, int numBatchInWindow) throws IOException {
        try (BufferedWriter bw = new BufferedWriter(new FileWriter(tempCfg.toFile()))) {
            bw.write("DATASET_NAME=" + dataset + "\n");
            bw.write("DATASET_PATH=datasets/" + dataset + ".txt\n");
            bw.write("DATASET_PATH_UTIL=datasets/" + dataset + "_util.txt\n");
            bw.write("MIN_SUP=" + getMinSup(dataset) + "\n");
            bw.write("MIN_UTIL=" + getMinUtil(dataset) + "\n");
            bw.write("MAX_REG=" + getMaxRegStream() + "\n");
            bw.write("MAX_LENGTH=3\n");
            bw.write("BATCH_SIZE=" + batchSize + "\n");
            bw.write("NUM_BATCH_IN_WINDOW=" + numBatchInWindow + "\n");
            bw.write("TOTAL_RUNS=3\n");
            bw.write("WARM_UP_RUNS=1\n");
        }
    }

    private static int[] getVaryingBatchSizes(String dataset) {
        switch (dataset) {
            case "sign": return new int[]{50, 100, 150, 200, 250};
            case "bms1": return new int[]{1000, 2000, 3000, 4000, 5000};
            case "bible": return new int[]{500, 1000, 1500, 2000, 2500};
            case "leviathan": return new int[]{500, 1000, 1500, 2000, 2500};
            default: return new int[]{500, 1000, 1500, 2000};
        }
    }

    private static int getFixedBatchSize(String dataset) {
        switch (dataset) {
            case "sign": return 100;
            case "bms1": return 3000;
            case "bible": return 2000;
            case "leviathan": return 1000;
            default: return 1000;
        }
    }

    private static double getMinSup(String dataset) {
        switch (dataset) {
            case "sign": return 150;
            case "bms1": return 250;
            case "bible": return 400;
            case "leviathan": return 100;
            default: return 200;
        }
    }

    private static double getMinUtil(String dataset) {
        switch (dataset) {
            case "sign": return 8000.0;
            case "bms1": return 5000.0;
            case "bible": return 15000.0;
            case "leviathan": return 9000.0;
            default: return 10000.0;
        }
    }

    private static int getMaxRegStream() { return 10; }

    private static Metrics extractMetrics(Path outputFile) {
        Metrics metrics = new Metrics();
        try (BufferedReader br = new BufferedReader(new FileReader(outputFile.toFile()))) {
            String line;
            while ((line = br.readLine()) != null) {
                if (line.contains("Average Runtime:")) {
                    Matcher m = Pattern.compile("Average Runtime:\\s+(\\d+)\\s+ms").matcher(line);
                    if (m.find()) metrics.runtime = Long.parseLong(m.group(1));
                } else if (line.contains("Total Patterns:")) {
                    Matcher m = Pattern.compile("Total Patterns:\\s+(\\d+)").matcher(line);
                    if (m.find()) metrics.patterns = Integer.parseInt(m.group(1));
                }
            }
        } catch (IOException e) {
            System.err.println("  Khong tim thay file: " + outputFile);
        }
        return metrics;
    }

    private static void saveSummary(Map<String, Map<Integer, Long>> byBatchSize,
                                    Map<String, Map<Integer, Metrics>> byNumBatch,
                                    Path outFile) throws IOException {
        try (BufferedWriter bw = new BufferedWriter(new FileWriter(outFile.toFile()))) {
            bw.write("=======================================================================\n");
            bw.write("BAO CAO THUC NGHIEM 4: KICH THUOC LO VA SO LUONG LO\n");
            bw.write("Thoi gian: " + new SimpleDateFormat("dd/MM/yyyy HH:mm:ss").format(new Date()) + "\n");
            bw.write("=======================================================================\n\n");

            bw.write("PHAN 1: THAY DOI KICH THUOC LO\n");
            bw.write("-----------------------------------------------------------------------\n");
            for (String dataset : DATASETS) {
                bw.write("DATASET: " + dataset.toUpperCase() + "\n");
                bw.write(String.format("%-15s | %-15s\n", "BATCH_SIZE", "Runtime (ms)"));
                bw.write("--------------------------------\n");
                Map<Integer, Long> res = byBatchSize.get(dataset);
                for (Integer bSize : res.keySet()) {
                    bw.write(String.format("%-15d | %-15d\n", bSize, res.get(bSize)));
                }
                bw.write("\n");
            }

            bw.write("PHAN 2: THAY DOI SO LUONG LO TRONG CUA SO\n");
            bw.write("-----------------------------------------------------------------------\n");
            for (String dataset : DATASETS) {
                bw.write("DATASET: " + dataset.toUpperCase()
                        + " (Fixed BATCH_SIZE: " + getFixedBatchSize(dataset) + ")\n");
                bw.write(String.format("%-15s | %-15s | %-15s\n",
                        "NUM_BATCHES", "Runtime (ms)", "Total Patterns"));
                bw.write("--------------------------------------------------\n");
                Map<Integer, Metrics> res = byNumBatch.get(dataset);
                for (Integer n : res.keySet()) {
                    Metrics m = res.get(n);
                    bw.write(String.format("%-15d | %-15d | %-15d\n", n, m.runtime, m.patterns));
                }
                bw.write("\n");
            }
        }
    }

    static final class Metrics {
        long runtime = 0;
        int patterns = 0;
    }
}
