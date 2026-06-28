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
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Properties;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Thuc nghiem 5: So sanh so luong mau khi nguong do thuong xuyen MAX_REG thay doi.
 */
public final class RegularityExperiment {

    private static final String[] DATASETS = {"sign", "bms1", "bible", "leviathan"};
    private static final int[] MAX_REGS = {5, 10, 15};

    public static void main(String[] args) throws IOException {
        new RegularityExperiment().run();
    }

    public void run() throws IOException {
        Path outDir = ExperimentConfig.outputDir(new Properties());
        String timestamp = new SimpleDateFormat("yyyyMMdd_HHmmss").format(new Date());
        Path tempCfg = outDir.resolve("__tmp_regularity.properties");
        Path summary = outDir.resolve("experiment_regularity_" + timestamp + ".txt");

        System.out.println("=======================================================================");
        System.out.println("THUC NGHIEM 5: VARYING MAX_REG (MOS-SPM vs Extended R-StreamHUSP)");
        System.out.println("=======================================================================\n");

        Map<String, Map<Integer, Map<String, Integer>>> patternResults = new LinkedHashMap<>();

        for (String dataset : DATASETS) {
            patternResults.put(dataset, new LinkedHashMap<>());
            for (int maxReg : MAX_REGS) {
                patternResults.get(dataset).put(maxReg, new HashMap<>());
                System.out.println(">>> " + dataset.toUpperCase() + " | MAX_REG = " + maxReg + " <<<");

                writeStreamConfig(tempCfg, dataset, maxReg);

                Path fileStream = outDir.resolve("rstream_husp_" + dataset + ".txt");
                Files.deleteIfExists(fileStream);
                System.out.print("  - Running Extended R-StreamHUSP... ");
                new ExtendedRStreamHusp().runAlgorithm(tempCfg.toString());
                int patternsStream = extractPatternCount(fileStream);
                patternResults.get(dataset).get(maxReg).put("ExRStreamHUSP", patternsStream);
                System.out.println("Found: " + patternsStream + " patterns");

                Path fileMos = outDir.resolve("mos_spm_" + dataset + ".txt");
                Files.deleteIfExists(fileMos);
                System.out.print("  - Running MOS-SPM...              ");
                new MosSpm().runAlgorithm(tempCfg.toString());
                int patternsMos = extractPatternCount(fileMos);
                patternResults.get(dataset).get(maxReg).put("MOS_SPM", patternsMos);
                System.out.println("Found: " + patternsMos + " patterns");
            }
            System.out.println("-----------------------------------------------------------------------");
        }

        printTable(patternResults);
        saveSummary(patternResults, summary);
        System.out.println("Bao cao tong hop: " + summary);
        Files.deleteIfExists(tempCfg);
    }

    private void writeStreamConfig(Path tempCfg, String dataset, int currentMaxReg) throws IOException {
        try (BufferedWriter bw = new BufferedWriter(new FileWriter(tempCfg.toFile()))) {
            bw.write("DATASET_NAME=" + dataset + "\n");
            bw.write("DATASET_PATH=datasets/" + dataset + ".txt\n");
            bw.write("DATASET_PATH_UTIL=datasets/" + dataset + "_util.txt\n");
            bw.write("MIN_SUP=" + getMinSup(dataset) + "\n");
            bw.write("MIN_UTIL=" + getMinUtil(dataset) + "\n");
            bw.write("MAX_REG=" + currentMaxReg + "\n");
            bw.write("MAX_LENGTH=3\n");
            bw.write("BATCH_SIZE=" + getBatchSize(dataset) + "\n");
            bw.write("NUM_BATCH_IN_WINDOW=3\n");
            bw.write("TOTAL_RUNS=1\n");
            bw.write("WARM_UP_RUNS=0\n");
        }
    }

    private static double getMinSup(String dataset) {
        switch (dataset) {
            case "sign": return 150;
            case "bms1": return 200;
            case "bible": return 400;
            case "leviathan": return 100;
            default: return 200;
        }
    }

    private static double getMinUtil(String dataset) {
        switch (dataset) {
            case "sign": return 10000.0;
            case "bms1": return 8000.0;
            case "bible": return 20000.0;
            case "leviathan": return 9000.0;
            default: return 10000.0;
        }
    }

    private static int getBatchSize(String dataset) {
        switch (dataset) {
            case "sign": return 100;
            case "bms1": return 3000;
            case "bible": return 2000;
            case "leviathan": return 1000;
            default: return 1000;
        }
    }

    private static int extractPatternCount(Path outputFile) {
        int patterns = 0;
        try (BufferedReader br = new BufferedReader(new FileReader(outputFile.toFile()))) {
            String line;
            while ((line = br.readLine()) != null) {
                if (line.contains("Total Patterns:")) {
                    Matcher m = Pattern.compile("Total Patterns:\\s+(\\d+)").matcher(line);
                    if (m.find()) patterns = Integer.parseInt(m.group(1));
                }
            }
        } catch (IOException e) {
            System.err.println("  Khong tim thay file: " + outputFile);
        }
        return patterns;
    }

    private static void printTable(Map<String, Map<Integer, Map<String, Integer>>> patternResults) {
        System.out.println("\nBANG 2: SO LUONG MAU TIM DUOC KHI THAY DOI MAX_REG");
        System.out.print(String.format("%-12s | ", "Dataset"));
        for (int maxReg : MAX_REGS) System.out.print(String.format("MAX_REG = %-16d | ", maxReg));
        System.out.println("\n" + String.format("%-12s | ", ""));
        for (int i = 0; i < MAX_REGS.length; i++) {
            System.out.print(String.format("%-11s %-11s | ", "ExRStream", "MOS-SPM"));
        }
        System.out.println("\n-------------------------------------------------------------------------------------------------");

        for (String dataset : DATASETS) {
            System.out.print(String.format("%-12s | ", dataset.toUpperCase()));
            Map<Integer, Map<String, Integer>> regMap = patternResults.get(dataset);
            for (int maxReg : MAX_REGS) {
                int countStream = regMap.getOrDefault(maxReg, new HashMap<>()).getOrDefault("ExRStreamHUSP", 0);
                int countMos = regMap.getOrDefault(maxReg, new HashMap<>()).getOrDefault("MOS_SPM", 0);
                System.out.print(String.format("%-11d %-11d | ", countStream, countMos));
            }
            System.out.println();
        }
        System.out.println("=================================================================================================\n");
    }

    private static void saveSummary(Map<String, Map<Integer, Map<String, Integer>>> patternResults,
                                    Path outFile) throws IOException {
        try (BufferedWriter bw = new BufferedWriter(new FileWriter(outFile.toFile()))) {
            bw.write("=================================================================================================\n");
            bw.write("BAO CAO THUC NGHIEM 5: VARYING MAX_REG\n");
            bw.write("Thoi gian: " + new SimpleDateFormat("dd/MM/yyyy HH:mm:ss").format(new Date()) + "\n");
            bw.write("=================================================================================================\n\n");

            bw.write("1. THONG SO CAU HINH CO DINH CHO TUNG DATASET\n");
            bw.write(String.format("%-12s | %-10s | %-12s | %-12s | %-15s\n",
                    "Dataset", "MIN_SUP", "MIN_UTIL", "BATCH_SIZE", "WINDOW_SIZE"));
            bw.write("-------------------------------------------------------------------------------------------------\n");
            for (String dataset : DATASETS) {
                bw.write(String.format("%-12s | %-10.1f | %-12.1f | %-12d | %-15s\n",
                        dataset.toUpperCase(), getMinSup(dataset), getMinUtil(dataset),
                        getBatchSize(dataset), "3 batches/window"));
            }
            bw.write("\n\n");

            bw.write("2. SO LUONG MAU TIM DUOC\n");
            bw.write("-------------------------------------------------------------------------------------------------\n");
            bw.write(String.format("%-12s | ", "Dataset"));
            for (int maxReg : MAX_REGS) bw.write(String.format("MAX_REG = %-16d | ", maxReg));
            bw.write("\n" + String.format("%-12s | ", ""));
            for (int i = 0; i < MAX_REGS.length; i++) {
                bw.write(String.format("%-11s %-11s | ", "ExRStream", "MOS-SPM"));
            }
            bw.write("\n-------------------------------------------------------------------------------------------------\n");

            for (String dataset : DATASETS) {
                bw.write(String.format("%-12s | ", dataset.toUpperCase()));
                Map<Integer, Map<String, Integer>> regMap = patternResults.get(dataset);
                for (int maxReg : MAX_REGS) {
                    int countStream = regMap.getOrDefault(maxReg, new HashMap<>()).getOrDefault("ExRStreamHUSP", 0);
                    int countMos = regMap.getOrDefault(maxReg, new HashMap<>()).getOrDefault("MOS_SPM", 0);
                    bw.write(String.format("%-11d %-11d | ", countStream, countMos));
                }
                bw.write("\n");
            }
            bw.write("=================================================================================================\n");
        }
    }
}
