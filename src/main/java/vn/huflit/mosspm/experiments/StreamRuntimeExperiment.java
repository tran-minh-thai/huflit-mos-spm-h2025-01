package vn.huflit.mosspm.experiments;

import vn.huflit.mosspm.common.ExperimentConfig;
import vn.huflit.mosspm.core.ExtendedRStreamHusp;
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
 * Thuc nghiem 2: So sanh thoi gian thuc thi tren luong khi MIN_SUP thay doi.
 */
public final class StreamRuntimeExperiment {

    private static final String[] DATASETS = {"sign", "bms1", "bible", "leviathan"};

    public static void main(String[] args) throws IOException {
        new StreamRuntimeExperiment().run();
    }

    public void run() throws IOException {
        Path outDir = ExperimentConfig.outputDir(new Properties());
        String timestamp = new SimpleDateFormat("yyyyMMdd_HHmmss").format(new Date());
        Path tempCfg = outDir.resolve("__tmp_stream_runtime.properties");
        Path summary = outDir.resolve("experiment_stream_runtime_" + timestamp + ".txt");

        System.out.println("=======================================================================");
        System.out.println("THUC NGHIEM 2: THOI GIAN THUC THI TREN LUONG (VARYING MIN_SUP)");
        System.out.println("=======================================================================\n");

        Map<String, Map<Double, Map<String, Long>>> times = new LinkedHashMap<>();

        for (String dataset : DATASETS) {
            times.put(dataset, new LinkedHashMap<>());
            double[] minSups = getVaryingMinSups(dataset);

            for (double currentMinSup : minSups) {
                times.get(dataset).put(currentMinSup, new LinkedHashMap<>());
                System.out.println(">>> " + dataset.toUpperCase() + " | MIN_SUP = " + currentMinSup + " <<<");

                writeStreamConfig(tempCfg, dataset, currentMinSup);

                Path fileStream = outDir.resolve("rstream_husp_" + dataset + ".txt");
                Files.deleteIfExists(fileStream);
                System.out.print("  - Running Extended R-StreamHUSP... ");
                new ExtendedRStreamHusp().runAlgorithm(tempCfg.toString());
                long tStream = extractRuntime(fileStream);
                times.get(dataset).get(currentMinSup).put("ExRStreamHUSP", tStream);
                System.out.println("Time: " + tStream + " ms");

                Path fileMos = outDir.resolve("mos_spm_" + dataset + ".txt");
                Files.deleteIfExists(fileMos);
                System.out.print("  - Running MOS-SPM...              ");
                new MosSpm().runAlgorithm(tempCfg.toString());
                long tMos = extractRuntime(fileMos);
                times.get(dataset).get(currentMinSup).put("MOS_SPM", tMos);
                System.out.println("Time: " + tMos + " ms");
            }
            System.out.println("-----------------------------------------------------------------------");
        }

        printChartData(times);
        saveSummary(times, summary);
        System.out.println("Bao cao tong hop: " + summary);

        Files.deleteIfExists(tempCfg);
    }

    private void writeStreamConfig(Path tempCfg, String dataset, double currentMinSup) throws IOException {
        try (BufferedWriter bw = new BufferedWriter(new FileWriter(tempCfg.toFile()))) {
            bw.write("DATASET_NAME=" + dataset + "\n");
            bw.write("DATASET_PATH=datasets/" + dataset + ".txt\n");
            bw.write("DATASET_PATH_UTIL=datasets/" + dataset + "_util.txt\n");

            bw.write("MIN_SUP=" + currentMinSup + "\n");
            bw.write("MIN_UTIL=" + getMinUtil(dataset) + "\n");
            bw.write("MAX_REG=" + getMaxRegStream() + "\n");
            bw.write("MAX_LENGTH=3\n");

            bw.write("BATCH_SIZE=" + getBatchSize(dataset) + "\n");
            bw.write("NUM_BATCH_IN_WINDOW=3\n");

            bw.write("TOTAL_RUNS=3\n");
            bw.write("WARM_UP_RUNS=1\n");
        }
    }

    private static double[] getVaryingMinSups(String dataset) {
        switch (dataset) {
            case "sign": return new double[]{100, 150, 200, 250, 300};
            case "bms1": return new double[]{150, 200, 250, 300, 350};
            case "bible": return new double[]{300, 400, 500, 600, 700};
            case "leviathan": return new double[]{50, 100, 150, 200, 250};
            default: return new double[]{100, 200, 300, 400};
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

    private static int getBatchSize(String dataset) {
        switch (dataset) {
            case "sign": return 150;
            case "bms1": return 3000;
            case "bible": return 2000;
            case "leviathan": return 1000;
            default: return 1000;
        }
    }

    private static long extractRuntime(Path outputFile) {
        long runtime = 0;
        try (BufferedReader br = new BufferedReader(new FileReader(outputFile.toFile()))) {
            String line;
            while ((line = br.readLine()) != null) {
                if (line.contains("Average Runtime:")) {
                    Matcher m = Pattern.compile("Average Runtime:\\s+(\\d+)\\s+ms").matcher(line);
                    if (m.find()) runtime = Long.parseLong(m.group(1));
                }
            }
        } catch (IOException e) {
            System.err.println("  Khong tim thay file: " + outputFile);
        }
        return runtime;
    }

    private static void printChartData(Map<String, Map<Double, Map<String, Long>>> times) {
        System.out.println("\nKET QUA: THOI GIAN THUC THI TREN LUONG (ms)");
        for (String dataset : DATASETS) {
            System.out.println("-----------------------------------------------------------------------");
            System.out.println("DATASET: " + dataset.toUpperCase());
            System.out.println(String.format("%-15s | %-20s | %-20s",
                    "MIN_SUP", "ExRStreamHUSP (ms)", "MOS-SPM (ms)"));
            System.out.println("-----------------------------------------------------------------------");
            Map<Double, Map<String, Long>> supsMap = times.get(dataset);
            for (Double minSup : supsMap.keySet()) {
                long tStream = supsMap.get(minSup).getOrDefault("ExRStreamHUSP", 0L);
                long tMos = supsMap.get(minSup).getOrDefault("MOS_SPM", 0L);
                System.out.println(String.format("%-15.1f | %-20d | %-20d", minSup, tStream, tMos));
            }
        }
        System.out.println("=======================================================================\n");
    }

    private static void saveSummary(Map<String, Map<Double, Map<String, Long>>> times, Path outFile) throws IOException {
        try (BufferedWriter bw = new BufferedWriter(new FileWriter(outFile.toFile()))) {
            bw.write("=======================================================================\n");
            bw.write("BAO CAO THUC NGHIEM 2: THOI GIAN THUC THI TREN LUONG\n");
            bw.write("Thoi gian: " + new SimpleDateFormat("dd/MM/yyyy HH:mm:ss").format(new Date()) + "\n");
            bw.write("=======================================================================\n\n");

            bw.write("1. THONG SO CAU HINH MOI TRUONG LUONG (sliding window)\n");
            bw.write(String.format("%-12s | %-12s | %-12s | %-10s | %-10s\n",
                    "Dataset", "MIN_UTIL", "BATCH_SIZE", "WINDOW", "MAX_REG"));
            bw.write("-----------------------------------------------------------------------\n");
            for (String dataset : DATASETS) {
                bw.write(String.format("%-12s | %-12.1f | %-12d | %-10d | %-10d\n",
                        dataset.toUpperCase(),
                        getMinUtil(dataset),
                        getBatchSize(dataset),
                        3,
                        getMaxRegStream()));
            }
            bw.write("\n\n");

            bw.write("2. DU LIEU THOI GIAN THUC THI (ms)\n");
            for (String dataset : DATASETS) {
                bw.write("-----------------------------------------------------------------------\n");
                bw.write("DATASET: " + dataset.toUpperCase() + "\n");
                bw.write(String.format("%-15s | %-20s | %-20s\n",
                        "MIN_SUP", "ExRStreamHUSP (ms)", "MOS-SPM (ms)"));
                bw.write("-----------------------------------------------------------------------\n");
                Map<Double, Map<String, Long>> supsMap = times.get(dataset);
                for (Double minSup : supsMap.keySet()) {
                    long tStream = supsMap.get(minSup).getOrDefault("ExRStreamHUSP", 0L);
                    long tMos = supsMap.get(minSup).getOrDefault("MOS_SPM", 0L);
                    bw.write(String.format("%-15.1f | %-20d | %-20d\n", minSup, tStream, tMos));
                }
            }
            bw.write("=======================================================================\n");
        }
    }
}
