package vn.huflit.mosspm;

import vn.huflit.mosspm.core.ExtendedChusp;
import vn.huflit.mosspm.core.ExtendedRStreamHusp;
import vn.huflit.mosspm.core.MosSpm;
import vn.huflit.mosspm.experiments.BatchTuningExperiment;
import vn.huflit.mosspm.experiments.CorrectnessExperiment;
import vn.huflit.mosspm.experiments.RegularityExperiment;
import vn.huflit.mosspm.experiments.StreamRuntimeExperiment;
import vn.huflit.mosspm.experiments.WindowMemoryExperiment;

import java.io.IOException;

/**
 * Diem vao chinh cua chuong trinh. Dispatch theo lenh con tu dong lenh.
 *
 * <p>Cach dung:
 * <pre>
 *   java -jar huflit-mos-spm.jar mos-spm  configs/sign.properties
 *   java -jar huflit-mos-spm.jar chusp    configs/bible.properties
 *   java -jar huflit-mos-spm.jar rstream  configs/leviathan.properties
 *   java -jar huflit-mos-spm.jar exp-correctness
 *   java -jar huflit-mos-spm.jar exp-stream-runtime
 *   java -jar huflit-mos-spm.jar exp-window-memory
 *   java -jar huflit-mos-spm.jar exp-batch-tuning
 *   java -jar huflit-mos-spm.jar exp-regularity
 *   java -jar huflit-mos-spm.jar exp-all
 * </pre>
 */
public final class App {

    private App() {}

    public static void main(String[] args) throws IOException {
        if (args.length == 0) {
            printUsage();
            return;
        }

        String command = args[0].toLowerCase();
        String configArg = args.length > 1 ? args[1] : "configs/sign.properties";

        switch (command) {
            case "mos-spm":
                new MosSpm().runAlgorithm(configArg);
                break;
            case "chusp":
                new ExtendedChusp().runAlgorithm(configArg);
                break;
            case "rstream":
                new ExtendedRStreamHusp().runAlgorithm(configArg);
                break;
            case "exp-correctness":
                new CorrectnessExperiment().run();
                break;
            case "exp-stream-runtime":
                new StreamRuntimeExperiment().run();
                break;
            case "exp-window-memory":
                new WindowMemoryExperiment().run();
                break;
            case "exp-batch-tuning":
                new BatchTuningExperiment().run();
                break;
            case "exp-regularity":
                new RegularityExperiment().run();
                break;
            case "exp-all":
                runAllExperiments();
                break;
            case "help":
            case "-h":
            case "--help":
                printUsage();
                break;
            default:
                System.err.println("Lenh khong hop le: " + command + "\n");
                printUsage();
                System.exit(1);
        }
    }

    private static void runAllExperiments() throws IOException {
        System.out.println("Chay tuan tu 5 thuc nghiem. Ket qua se duoc luu trong thu muc results/.\n");
        new CorrectnessExperiment().run();
        new StreamRuntimeExperiment().run();
        new WindowMemoryExperiment().run();
        new BatchTuningExperiment().run();
        new RegularityExperiment().run();
        System.out.println("\nHoan tat toan bo thuc nghiem.");
    }

    private static void printUsage() {
        System.out.println("HUFLIT MOS-SPM (NCKH cap truong H2025-01)");
        System.out.println("Cu phap: java -jar huflit-mos-spm.jar <command> [args]");
        System.out.println();
        System.out.println("Lenh chay don thuat toan:");
        System.out.println("  mos-spm <config>     Chay MOS-SPM voi mot cau hinh");
        System.out.println("  chusp <config>       Chay Extended CHUSP (baseline tinh)");
        System.out.println("  rstream <config>     Chay Extended R-StreamHUSP (baseline luong)");
        System.out.println();
        System.out.println("Lenh chay thuc nghiem (5 kich ban):");
        System.out.println("  exp-correctness      Thuc nghiem 1: tinh dung dan");
        System.out.println("  exp-stream-runtime   Thuc nghiem 2: thoi gian khi MIN_SUP thay doi");
        System.out.println("  exp-window-memory    Thuc nghiem 3: bo nho khi kich thuoc cua so thay doi");
        System.out.println("  exp-batch-tuning     Thuc nghiem 4: anh huong cua kich thuoc/so luong lo");
        System.out.println("  exp-regularity       Thuc nghiem 5: so sanh khi MAX_REG thay doi");
        System.out.println("  exp-all              Chay tat ca 5 thuc nghiem tuan tu");
        System.out.println();
        System.out.println("Vi du:");
        System.out.println("  java -jar huflit-mos-spm.jar mos-spm configs/sign.properties");
        System.out.println("  java -jar huflit-mos-spm.jar exp-all");
    }
}
