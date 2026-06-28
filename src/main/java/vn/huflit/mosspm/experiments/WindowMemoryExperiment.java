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
 * Thuc nghiem 3: Bo nho su dung khi kich thuoc cua so (so lo trong cua so) thay doi.
 */
public final class WindowMemoryExperiment {

    private static final String[] DATASETS = {"sign", "bms1", "bible", "leviathan"};
    private static final int[] WINDOW_SIZES = {2, 3, 4, 5, 6};

    public static void main(String[] args) throws IOException {
        new WindowMemoryExperiment().run();
    }

    public void run() throws IOException {
        Path outDir = ExperimentConfig.outputDir(new Properties());
        String timestamp = new SimpleDateFormat("yyyyMMdd_HHmmss").format(new Date());
        Path tempCfg = outDir.resolve("__tmp_window_memory.properties");
        Path summary = outDir.resolve("experiment_window_memory_" + timestamp + ".txt");

        System.out.println("=======================================================================");
        System.out.println("THUC NGHIEM 3: BO NHO SU DUNG (VARYING WINDOW SIZE)");
        System.out.println("=======================================================================\n");

        Map<String, Map<Integer, Map<String, Double>>> mems = new LinkedHashMap<>();

        for (String dataset : DATASETS) {
            mems.put(dataset, new LinkedHashMap<>());
            for (int windowSize : WINDOW_SIZES) {
                mems.get(dataset).put(windowSize, new LinkedHashMap<>());
                System.out.println(">>> " + dataset.toUpperCase()
                        + " | WINDOW_SIZE = " + windowSize + " lo <<<");

                writeStreamConfig(tempCfg, dataset, windowSize);

                Path fileStream = outDir.resolve("rstream_husp_" + dataset + ".txt");
                Files.deleteIfExists(fileStream);
                System.out.print("  - Running Extended R-StreamHUSP... ");
                new ExtendedRStreamHusp().runAlgorithm(tempCfg.toString());
                double mStream = extractPeakMemory(fileStream);
                mems.get(dataset).get(windowSize).put("ExRStreamHUSP", mStream);
                System.out.println("Peak RAM: " + String.format("%.2f", mStream) + " MB");

                Path fileMos = outDir.resolve("mos_spm_" + dataset + ".txt");
                Files.deleteIfExists(fileMos);
                System.out.print("  - Running MOS-SPM...              ");
                new MosSpm().runAlgorithm(tempCfg.toString());
                double mMos = extractPeakMemory(fileMos);
                mems.get(dataset).get(windowSize).put("MOS_SPM", mMos);
                System.out.println("Peak RAM: " + String.format("%.2f", mMos) + " MB");
            }
            System.out.println("-----------------------------------------------------------------------");
        }

        printChartData(mems);
        saveSummary(mems, summary);
        System.out.println("Bao cao tong hop: " + summary);

        Files.deleteIfExists(tempCfg);
    }

    private void writeStreamConfig(Path tempCfg, String dataset, int windowSize) throws IOException {
        try (BufferedWriter bw = new BufferedWriter(new FileWriter(tempCfg.toFile()))) {
            bw.write("DATASET_NAME=" + dataset + "\n");
            bw.write("DATASET_PATH=datasets/" + dataset + ".txt\n");
            bw.write("DATASET_PATH_UTIL=datasets/" + dataset + "_util.txt\n");

            bw.write("MIN_SUP=" + getMinSup(dataset) + "\n");
            bw.write("MIN_UTIL=" + getMinUtil(dataset) + "\n");
            bw.write("MAX_REG=" + getMaxRegStream() + "\n");
            bw.write("MAX_LENGTH=3\n");

            bw.write("BATCH_SIZE=" + getBatchSize(dataset) + "\n");
            bw.write("NUM_BATCH_IN_WINDOW=" + windowSize + "\n");

            bw.write("TOTAL_RUNS=3\n");
            bw.write("WARM_UP_RUNS=1\n");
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

    private static int getBatchSize(String dataset) {
        switch (dataset) {
            case "sign": return 100;
            case "bms1": return 3000;
            case "bible": return 2000;
            case "leviathan": return 1000;
            default: return 1000;
        }
    }

    private static double extractPeakMemory(Path outputFile) {
        double memory = 0.0;
        try (BufferedReader br = new BufferedReader(new FileReader(outputFile.toFile()))) {
            String line;
            while ((line = br.readLine()) != null) {
                if (line.contains("Peak Memory:")) {
                    Matcher m = Pattern.compile("Peak Memory:\\s+([0-9.]+)\\s+MB").matcher(line);
                    if (m.find()) memory = Double.parseDouble(m.group(1));
                }
            }
        } catch (IOException e) {
            System.err.println("  Khong tim thay file: " + outputFile);
        }
        return memory;
    }

    private static void printChartData(Map<String, Map<Integer, Map<String, Double>>> mems) {
        System.out.println("\nKET QUA: BO NHO SU DUNG TOI DA (MB)");
        for (String dataset : DATASETS) {
            System.out.println("-----------------------------------------------------------------------");
            System.out.println("DATASET: " + dataset.toUpperCase());
            System.out.println(String.format("%-15s | %-20s | %-20s",
                    "WINDOW_SIZE", "ExRStreamHUSP (MB)", "MOS-SPM (MB)"));
            System.out.println("-----------------------------------------------------------------------");
            Map<Integer, Map<String, Double>> sizesMap = mems.get(dataset);
            for (Integer w : sizesMap.keySet()) {
                double mStream = sizesMap.get(w).getOrDefault("ExRStreamHUSP", 0.0);
                double mMos = sizesMap.get(w).getOrDefault("MOS_SPM", 0.0);
                System.out.println(String.format("%-15d | %-20.2f | %-20.2f", w, mStream, mMos));
            }
        }
        System.out.println("=======================================================================\n");
    }

    private static void saveSummary(Map<String, Map<Integer, Map<String, Double>>> mems, Path outFile) throws IOException {
        try (BufferedWriter bw = new BufferedWriter(new FileWriter(outFile.toFile()))) {
            bw.write("=======================================================================\n");
            bw.write("BAO CAO THUC NGHIEM 3: BO NHO SU DUNG\n");
            bw.write("Thoi gian: " + new SimpleDateFormat("dd/MM/yyyy HH:mm:ss").format(new Date()) + "\n");
            bw.write("=======================================================================\n\n");

            bw.write("1. THONG SO CAU HINH CO DINH CHO TUNG DATASET\n");
            bw.write(String.format("%-12s | %-10s | %-12s | %-12s | %-10s\n",
                    "Dataset", "MIN_SUP", "MIN_UTIL", "BATCH_SIZE", "MAX_REG"));
            bw.write("-----------------------------------------------------------------------\n");
            for (String dataset : DATASETS) {
                bw.write(String.format("%-12s | %-10.1f | %-12.1f | %-12d | %-10d\n",
                        dataset.toUpperCase(), getMinSup(dataset), getMinUtil(dataset),
                        getBatchSize(dataset), getMaxRegStream()));
            }
            bw.write("\n\n");

            bw.write("2. DU LIEU BO NHO TOI DA (MB)\n");
            for (String dataset : DATASETS) {
                bw.write("-----------------------------------------------------------------------\n");
                bw.write("DATASET: " + dataset.toUpperCase() + "\n");
                bw.write(String.format("%-15s | %-20s | %-20s\n",
                        "WINDOW_SIZE", "ExRStreamHUSP (MB)", "MOS-SPM (MB)"));
                bw.write("-----------------------------------------------------------------------\n");
                Map<Integer, Map<String, Double>> sizesMap = mems.get(dataset);
                for (Integer w : sizesMap.keySet()) {
                    double mStream = sizesMap.get(w).getOrDefault("ExRStreamHUSP", 0.0);
                    double mMos = sizesMap.get(w).getOrDefault("MOS_SPM", 0.0);
                    bw.write(String.format("%-15d | %-20.2f | %-20.2f\n", w, mStream, mMos));
                }
            }
            bw.write("=======================================================================\n");
        }
    }
}
