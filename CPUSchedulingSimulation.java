package cpuscheduling;

import java.util.*;
import java.util.stream.*;

public class CPUSchedulingGridSim {

    static final String RESET   = "\u001B[0m";
    static final String BOLD    = "\u001B[1m";
    static final String CYAN    = "\u001B[36m";
    static final String YELLOW  = "\u001B[33m";
    static final String GREEN   = "\u001B[32m";
    static final String RED     = "\u001B[31m";
    static final String BLUE    = "\u001B[34m";
    static final String MAGENTA = "\u001B[35m";
    static final String WHITE   = "\u001B[37m";
    static final String BGGRAY  = "\u001B[100m";

    //
    //  MODEL: CPU RESOURCE
    //
    static class CpuResource {
        final String id, brand, model;
        final int    mips, cores;
        final double clockGHz;
        long   totalBusyTimeMs = 0;
        long   totalIdleTimeMs = 0;
        int    tasksProcessed  = 0;
        long   simulatedClock  = 0;

        CpuResource(String id, String brand, String model,
                    int mips, int cores, double clockGHz) {
            this.id = id; this.brand = brand; this.model = model;
            this.mips = mips; this.cores = cores; this.clockGHz = clockGHz;
        }

        double executeMs(long instructions) {
            return instructions / (double) mips;
        }

        void reset() {
            totalBusyTimeMs = 0; totalIdleTimeMs = 0;
            tasksProcessed  = 0; simulatedClock  = 0;
        }

        double utilizationPct(long totalSimMs) {
            if (totalSimMs == 0) return 0.0;
            return (totalBusyTimeMs / (double) totalSimMs) * 100.0;
        }

        double idlePct(long totalSimMs) {
            return 100.0 - utilizationPct(totalSimMs);
        }

        String brandColor() {
            return brand.equalsIgnoreCase("Intel") ? BLUE : RED;
        }

        @Override
        public String toString() {
            return String.format("%s%s%s [%s | %d MIPS | %d cores | %.1f GHz]",
                    brandColor(), model, RESET, brand, mips, cores, clockGHz);
        }
    }

    //
    //  MODEL: PROCESS / TASK
    //
    static class Process {
        final String pid, name;
        final long   instructions;
        final int    arrivalTime, priority;

        String assignedCpuId    = "-";
        double executionTimeMs  = 0;
        double waitingTimeMs    = 0;
        double turnaroundTimeMs = 0;
        double startTimeMs      = 0;
        double finishTimeMs     = 0;
        int    quantumSlicesUsed= 0;

        Process(String pid, String name, long instructions,
                int arrivalTime, int priority) {
            this.pid = pid; this.name = name;
            this.instructions = instructions;
            this.arrivalTime  = arrivalTime;
            this.priority     = priority;
        }

        Process copy() {
            return new Process(pid, name, instructions, arrivalTime, priority);
        }
    }

    //
    //  RESULT
    //
    static class SchedulingResult {
        final String        algorithm;
        final CpuResource   cpu;
        final List<Process> completedProcesses;
        final long          totalSimTimeMs;

        SchedulingResult(String algorithm, CpuResource cpu,
                         List<Process> completed, long simTimeMs) {
            this.algorithm          = algorithm;
            this.cpu                = cpu;
            this.completedProcesses = completed;
            this.totalSimTimeMs     = simTimeMs;
        }

        double avgExecutionTimeMs() {
            return completedProcesses.stream()
                    .mapToDouble(p -> p.executionTimeMs).average().orElse(0);
        }
        double avgWaitingTimeMs() {
            return completedProcesses.stream()
                    .mapToDouble(p -> p.waitingTimeMs).average().orElse(0);
        }
        double avgTurnaroundTimeMs() {
            return completedProcesses.stream()
                    .mapToDouble(p -> p.turnaroundTimeMs).average().orElse(0);
        }
        double cpuUtilization()  { return cpu.utilizationPct(totalSimTimeMs); }
        double idleTimePct()     { return cpu.idlePct(totalSimTimeMs); }
        double throughput() {
            if (totalSimTimeMs == 0) return 0;
            return (completedProcesses.size() / (double) totalSimTimeMs) * 1000.0;
        }
    }

    //
    //  CONFIG — replaces record (Java 11 compatible)

    static class Config {
        final String algo, cpuModel;
        final int    mips;
        final double avgExec, avgWait, util, throughput;

        Config(String algo, String cpuModel, int mips,
               double avgExec, double avgWait, double util, double throughput) {
            this.algo       = algo;   this.cpuModel   = cpuModel;
            this.mips       = mips;   this.avgExec    = avgExec;
            this.avgWait    = avgWait; this.util       = util;
            this.throughput = throughput;
        }
    }

    //
    //  SCHEDULER: FCFS
    //
    static SchedulingResult runFCFS(CpuResource cpu, List<Process> processes) {
        cpu.reset();
        List<Process> queue = processes.stream()
                .sorted(Comparator.comparingInt(p -> p.arrivalTime))
                .map(Process::copy).collect(Collectors.toList());

        double clock = 0;
        List<Process> done = new ArrayList<>();

        for (Process p : queue) {
            if (clock < p.arrivalTime) {
                cpu.totalIdleTimeMs += (long)(p.arrivalTime - clock);
                clock = p.arrivalTime;
            }
            double execMs        = cpu.executeMs(p.instructions);
            p.assignedCpuId      = cpu.id;
            p.startTimeMs        = clock;
            p.executionTimeMs    = execMs;
            p.waitingTimeMs      = Math.max(0, clock - p.arrivalTime);
            p.finishTimeMs       = clock + execMs;
            p.turnaroundTimeMs   = p.finishTimeMs - p.arrivalTime;
            cpu.totalBusyTimeMs += (long) execMs;
            cpu.tasksProcessed++;
            clock += execMs;
            done.add(p);
        }
        cpu.simulatedClock = (long) clock;
        return new SchedulingResult("FCFS", cpu, done, (long) clock);
    }

    //
    //  SCHEDULER: SJF
    //
    static SchedulingResult runSJF(CpuResource cpu, List<Process> processes) {
        cpu.reset();
        List<Process> remaining = processes.stream()
                .map(Process::copy).collect(Collectors.toList());

        double clock = 0;
        List<Process> done  = new ArrayList<>();
        List<Process> ready = new ArrayList<>();

        while (!remaining.isEmpty() || !ready.isEmpty()) {
            final double ct = clock;
            List<Process> arrived = remaining.stream()
                    .filter(p -> p.arrivalTime <= ct)
                    .collect(Collectors.toList());
            ready.addAll(arrived);
            remaining.removeAll(arrived);

            if (ready.isEmpty()) {
                int next = remaining.stream()
                        .mapToInt(p -> p.arrivalTime).min().orElse(0);
                cpu.totalIdleTimeMs += (long)(next - clock);
                clock = next;
                continue;
            }

            ready.sort(Comparator.comparingLong(p -> p.instructions));
            Process p            = ready.remove(0);
            double execMs        = cpu.executeMs(p.instructions);
            p.assignedCpuId      = cpu.id;
            p.startTimeMs        = clock;
            p.executionTimeMs    = execMs;
            p.waitingTimeMs      = Math.max(0, clock - p.arrivalTime);
            p.finishTimeMs       = clock + execMs;
            p.turnaroundTimeMs   = p.finishTimeMs - p.arrivalTime;
            cpu.totalBusyTimeMs += (long) execMs;
            cpu.tasksProcessed++;
            clock += execMs;
            done.add(p);
        }
        cpu.simulatedClock = (long) clock;
        return new SchedulingResult("SJF", cpu, done, (long) clock);
    }

    //
    //  SCHEDULER: ROUND ROBIN
    //
    static SchedulingResult runRoundRobin(CpuResource cpu,
                                          List<Process> processes,
                                          double quantumMs) {
        cpu.reset();
        Map<String, Long> remaining = new LinkedHashMap<>();
        List<Process> copies = processes.stream().map(Process::copy)
                .sorted(Comparator.comparingInt(p -> p.arrivalTime))
                .collect(Collectors.toList());
        for (Process p : copies) remaining.put(p.pid, p.instructions);

        Queue<Process> readyQ = new LinkedList<>();
        List<Process>  pool   = new ArrayList<>(copies);
        double         clock  = 0;
        List<Process>  done   = new ArrayList<>();

        List<Process> init = pool.stream()
                .filter(p -> p.arrivalTime <= 0).collect(Collectors.toList());
        readyQ.addAll(init);
        pool.removeAll(init);

        while (!readyQ.isEmpty() || !pool.isEmpty()) {
            if (readyQ.isEmpty()) {
                int next = pool.stream().mapToInt(p -> p.arrivalTime).min().orElse(0);
                cpu.totalIdleTimeMs += (long)(next - clock);
                clock = next;
                final double c1 = clock;
                List<Process> newArrivals = pool.stream()
                        .filter(p -> p.arrivalTime <= c1).collect(Collectors.toList());
                readyQ.addAll(newArrivals);
                pool.removeAll(newArrivals);
                continue;
            }

            Process p        = readyQ.poll();
            long    remInstr = remaining.get(p.pid);
            long    miPerQ   = (long)(quantumMs * cpu.mips);

            if (remInstr <= miPerQ) {
                double execSlice     = cpu.executeMs(remInstr);
                remaining.put(p.pid, 0L);
                if (p.startTimeMs == 0 && clock > 0) p.startTimeMs = clock;
                p.finishTimeMs       = clock + execSlice;
                p.executionTimeMs    = cpu.executeMs(p.instructions);
                p.waitingTimeMs      = Math.max(0, p.finishTimeMs - p.arrivalTime - p.executionTimeMs);
                p.turnaroundTimeMs   = p.finishTimeMs - p.arrivalTime;
                p.assignedCpuId      = cpu.id;
                p.quantumSlicesUsed++;
                cpu.totalBusyTimeMs += (long) execSlice;
                cpu.tasksProcessed++;
                clock += execSlice;
                done.add(p);
            } else {
                remaining.put(p.pid, remInstr - miPerQ);
                p.quantumSlicesUsed++;
                if (p.startTimeMs == 0 && p.quantumSlicesUsed == 1) p.startTimeMs = clock;
                cpu.totalBusyTimeMs += (long) quantumMs;
                clock += quantumMs;

                final double c2 = clock;
                List<Process> newArrivals = pool.stream()
                        .filter(pr -> pr.arrivalTime <= c2).collect(Collectors.toList());
                readyQ.addAll(newArrivals);
                pool.removeAll(newArrivals);
                readyQ.add(p);
            }
        }
        cpu.simulatedClock = (long) clock;
        return new SchedulingResult("RR(q=" + (int)quantumMs + "ms)", cpu, done, (long) clock);
    }

    //
    //  DISPLAY
    //
    static void printBanner() {
        System.out.println();
        System.out.println(BOLD+CYAN+"╔══════════════════════════════════════════════════════════════════════════╗"+RESET);
        System.out.println(BOLD+CYAN+"║"+RESET+BOLD+"   CPU SCHEDULING & EXECUTION TIME OPTIMIZATION  —  GridSim Project 1   "+CYAN+"║"+RESET);
        System.out.println(BOLD+CYAN+"╠══════════════════════════════════════════════════════════════════════════╣"+RESET);
        System.out.println(BOLD+CYAN+"║"+RESET+
                "   Algorithms : "+YELLOW+"FCFS"+RESET+"  |  "+GREEN+"SJF"+RESET+"  |  "+MAGENTA+"Round Robin"+RESET+
                "                                         "+CYAN+"║"+RESET);
        System.out.println(BOLD+CYAN+"╚══════════════════════════════════════════════════════════════════════════╝"+RESET);
        System.out.println();
    }

    static void printSection(String title) {
        System.out.println();
        System.out.println(BOLD+BGGRAY+WHITE+"  ──  "+title.toUpperCase()+"  ──  "+RESET);
        System.out.println();
    }

    static void printProcessTable(List<Process> processes) {
        System.out.printf(BOLD+"  %-10s %-20s %12s %12s %6s%n"+RESET,
                "PID","Name","Instructions","Arrival(ms)","Prio");
        System.out.println("  "+"─".repeat(65));
        for (Process p : processes)
            System.out.printf("  %-10s %-20s %10d MI %10d ms   %4d%n",
                    p.pid, p.name, p.instructions, p.arrivalTime, p.priority);
    }

    static void printCpuTable(List<CpuResource> cpus) {
        System.out.printf(BOLD+"  %-8s %-12s %-22s %8s %7s %8s%n"+RESET,
                "ID","Brand","Model","MIPS","Cores","GHz");
        System.out.println("  "+"─".repeat(70));
        for (CpuResource c : cpus)
            System.out.printf("  %-8s %s%-12s%s %-22s %8d %7d %8.1f%n",
                    c.id, c.brandColor(), c.brand, RESET,
                    c.model, c.mips, c.cores, c.clockGHz);
    }

    static String algColor(String algorithm) {
        if (algorithm.startsWith("FCFS")) return YELLOW;
        if (algorithm.startsWith("SJF"))  return GREEN;
        return MAGENTA;
    }

    static void printSchedulingDetail(SchedulingResult r) {
        System.out.printf("%n"+BOLD+"%s  [%s]  on %s (%d MIPS)%n"+RESET,
                algColor(r.algorithm), r.algorithm, r.cpu.model, r.cpu.mips);
        System.out.println("  "+"─".repeat(90));
        System.out.printf(BOLD+"  %-10s %-18s %10s %10s %10s %10s %10s %8s%n"+RESET,
                "PID","Name","ExecMs","WaitMs","TAMs","StartMs","FinishMs","Slices");
        System.out.println("  "+"─".repeat(90));

        for (int i = 0; i < r.completedProcesses.size(); i++) {
            Process p = r.completedProcesses.get(i);
            String rowColor = (i % 2 == 0) ? "" : WHITE;
            System.out.printf(rowColor+"  %-10s %-18s %10.1f %10.1f %10.1f %10.1f %10.1f %8d%n"+RESET,
                    p.pid, p.name,
                    p.executionTimeMs, p.waitingTimeMs,
                    p.turnaroundTimeMs, p.startTimeMs, p.finishTimeMs,
                    p.quantumSlicesUsed);
        }

        System.out.println("  "+"─".repeat(90));
        System.out.printf(BOLD+"  %-28s %10.2f ms%n"+RESET,  "Avg Execution Time:", r.avgExecutionTimeMs());
        System.out.printf(BOLD+"  %-28s %10.2f ms%n"+RESET,  "Avg Waiting Time:",   r.avgWaitingTimeMs());
        System.out.printf(BOLD+"  %-28s %10.2f ms%n"+RESET,  "Avg Turnaround Time:",r.avgTurnaroundTimeMs());
        System.out.printf(BOLD+"  %-28s %10.2f ms%n"+RESET,  "Total Sim Time:",     (double)r.totalSimTimeMs);
        System.out.printf(BOLD+"  %-28s %10.2f%%%n"+RESET,   "CPU Utilization:",    r.cpuUtilization());
        System.out.printf(BOLD+"  %-28s %10.2f%%%n"+RESET,   "Idle Time:",          r.idleTimePct());
        System.out.printf(BOLD+"  %-28s %10.4f tasks/sec%n"+RESET,"Throughput:",     r.throughput());
    }

    static void printBar(String label, double value, double max, String color, int width) {
        int filled = Math.max(0, Math.min((int)((value / max) * width), width));
        String bar = color + "█".repeat(filled) + RESET + "░".repeat(width - filled);
        System.out.printf("  %-30s %s %6.1f%%%n", label, bar, value);
    }

    static void printComparisonMatrix(Map<String, List<SchedulingResult>> all,
                                      List<CpuResource> cpus) {
        printSection("FULL COMPARISON MATRIX — ALL ALGORITHMS × ALL CPUs");
        System.out.printf(BOLD+"  %-14s %-22s %12s %12s %12s %10s %12s%n"+RESET,
                "Algorithm","CPU Model",
                "AvgExec(ms)","AvgWait(ms)","AvgTA(ms)","Util%","Throughput");
        System.out.println("  "+"═".repeat(98));

        String[] algOrder  = {"FCFS","SJF","RR"};
        String[] algColors = {YELLOW, GREEN, MAGENTA};

        for (int ai = 0; ai < algOrder.length; ai++) {
            String color = algColors[ai];
            for (CpuResource cpu : cpus) {
                String key = algOrder[ai]+"_"+cpu.id;
                List<SchedulingResult> rList = all.get(key);
                if (rList == null || rList.isEmpty()) continue;
                SchedulingResult r = rList.get(0);
                System.out.printf(color+"  %-14s"+RESET+" %-22s %12.2f %12.2f %12.2f %10.2f %12.4f%n",
                        r.algorithm, cpu.model,
                        r.avgExecutionTimeMs(), r.avgWaitingTimeMs(),
                        r.avgTurnaroundTimeMs(), r.cpuUtilization(), r.throughput());
            }
            System.out.println("  "+"─".repeat(98));
        }
    }

    static void printUtilizationChart(Map<String, List<SchedulingResult>> all,
                                      List<CpuResource> cpus) {
        printSection("CPU UTILIZATION BAR CHART");
        String[] algOrder  = {"FCFS","SJF","RR"};
        String[] algColors = {YELLOW, GREEN, MAGENTA};

        for (CpuResource cpu : cpus) {
            System.out.printf(BOLD+"%n  %s (%d MIPS | %d cores)%n"+RESET,
                    cpu.model, cpu.mips, cpu.cores);
            for (int ai = 0; ai < algOrder.length; ai++) {
                String key = algOrder[ai]+"_"+cpu.id;
                List<SchedulingResult> rList = all.get(key);
                if (rList == null || rList.isEmpty()) continue;
                SchedulingResult r = rList.get(0);
                String algLabel = r.algorithm.split("\\(")[0];
                printBar(algLabel+" Util:", r.cpuUtilization(), 100.0, algColors[ai], 40);
                printBar(algLabel+" Idle:", r.idleTimePct(),    100.0, RED,            40);
            }
        }
    }

    static void printScalabilityAnalysis(Map<String, List<SchedulingResult>> all,
                                         List<CpuResource> cpus) {
        printSection("MIPS SCALABILITY — EFFECT OF PROCESSOR SPEED ON AVG EXEC TIME");
        String[] algOrder  = {"FCFS","SJF","RR"};
        String[] algColors = {YELLOW, GREEN, MAGENTA};

        for (int ai = 0; ai < algOrder.length; ai++) {
            String alg   = algOrder[ai];
            String color = algColors[ai];
            System.out.printf(BOLD+color+"%n  Algorithm: %s%n"+RESET, alg);
            System.out.printf(BOLD+"  %-22s %10s %14s %14s%n"+RESET,
                    "CPU","MIPS","AvgExecMs","Speedup vs Slowest");

            CpuResource slowest = cpus.stream()
                    .min(Comparator.comparingInt(c -> c.mips)).orElse(cpus.get(0));
            String bKey = alg+"_"+slowest.id;
            double baseExec = 1.0;
            if (all.containsKey(bKey) && !all.get(bKey).isEmpty())
                baseExec = all.get(bKey).get(0).avgExecutionTimeMs();

            for (CpuResource cpu : cpus) {
                String key = alg+"_"+cpu.id;
                List<SchedulingResult> rList = all.get(key);
                if (rList == null || rList.isEmpty()) continue;
                double exec    = rList.get(0).avgExecutionTimeMs();
                double speedup = baseExec / exec;
                int    bar     = (int)(speedup * 5);
                System.out.printf(color+"  %-22s %10d %14.2f %12.2fx  %s%n"+RESET,
                        cpu.model, cpu.mips, exec, speedup,
                        "▓".repeat(Math.min(bar, 35)));
            }
        }
    }

    static void printIdleSummary(List<CpuResource> cpus) {
        printSection("PROCESSOR IDLE TIME SUMMARY");
        System.out.printf(BOLD+"  %-22s %10s %14s %14s%n"+RESET,
                "CPU Model","MIPS","Busy Time(ms)","Idle Time(ms)");
        System.out.println("  "+"─".repeat(64));
        for (CpuResource cpu : cpus)
            System.out.printf("  %-22s %10d %14d %14d%n",
                    cpu.model, cpu.mips,
                    cpu.totalBusyTimeMs, cpu.totalIdleTimeMs);
    }

    static void printWinner(Map<String, List<SchedulingResult>> all,
                            List<CpuResource> cpus) {
        printSection("BEST CONFIGURATION RANKING");
        List<Config> configs = new ArrayList<>();

        for (String alg : new String[]{"FCFS","SJF","RR"}) {
            for (CpuResource cpu : cpus) {
                String key = alg+"_"+cpu.id;
                List<SchedulingResult> rList = all.get(key);
                if (rList == null || rList.isEmpty()) continue;
                SchedulingResult r = rList.get(0);
                configs.add(new Config(r.algorithm, cpu.model, cpu.mips,
                        r.avgExecutionTimeMs(), r.avgWaitingTimeMs(),
                        r.cpuUtilization(), r.throughput()));
            }
        }

        System.out.println(BOLD+"  Ranked by Lowest Average Execution Time (best → worst):"+RESET);
        System.out.printf(BOLD+"  %-5s %-14s %-22s %10s %10s %10s %10s%n"+RESET,
                "Rank","Algorithm","CPU","AvgExec","AvgWait","Util%","Throughput");
        System.out.println("  "+"─".repeat(85));

        configs.sort(Comparator.comparingDouble(c -> c.avgExec));
        String[] medals = {"[1]","[2]","[3]"};

        for (int i = 0; i < configs.size(); i++) {
            Config c     = configs.get(i);
            String medal = i < 3 ? medals[i] : String.format("%3d.", i+1);
            String color = i == 0 ? YELLOW : i == 1 ? WHITE : i == 2 ? GREEN : RESET;
            System.out.printf(color+"  %-5s %-14s %-22s %10.2f %10.2f %10.2f %10.4f%n"+RESET,
                    medal, c.algo, c.cpuModel,
                    c.avgExec, c.avgWait, c.util, c.throughput);
        }

        Config winner = configs.get(0);
        System.out.println();
        System.out.println(BOLD+GREEN+
                "  WINNER : "+winner.algo+" on "+winner.cpuModel+
                " ("+winner.mips+" MIPS) → AvgExec = "+
                String.format("%.2f", winner.avgExec)+" ms"+RESET);

        configs.sort((a, b) -> Double.compare(b.throughput, a.throughput));
        Config fastTp = configs.get(0);
        System.out.println(BOLD+CYAN+
                "  BEST THROUGHPUT      : "+fastTp.algo+" on "+fastTp.cpuModel+
                " → "+String.format("%.4f", fastTp.throughput)+" tasks/sec"+RESET);

        configs.sort((a, b) -> Double.compare(b.util, a.util));
        Config bestUtil = configs.get(0);
        System.out.println(BOLD+MAGENTA+
                "  BEST CPU UTILIZATION : "+bestUtil.algo+" on "+bestUtil.cpuModel+
                " → "+String.format("%.1f", bestUtil.util)+"%"+RESET);
    }

    //
    //  MAIN
    //
    public static void main(String[] args) {

        printBanner();

        //  CPU Resources
        List<CpuResource> cpus = new ArrayList<>();
        cpus.add(new CpuResource("CPU-1","Intel","Core i9-13900K", 85000, 24, 5.8));
        cpus.add(new CpuResource("CPU-2","AMD",  "Ryzen 9 7950X",  78000, 16, 5.7));
        cpus.add(new CpuResource("CPU-3","Intel","Xeon W9-3595X",  72000, 60, 4.8));
        cpus.add(new CpuResource("CPU-4","AMD",  "EPYC 9754",      55000,128, 3.1));

        // Processes
        List<Process> processes = new ArrayList<>();
        processes.add(new Process("P1",  "MatrixMultiply",   85000,   0, 2));
        processes.add(new Process("P2",  "VideoEncode",     120000,  50, 3));
        processes.add(new Process("P3",  "DBQuerySort",      30000, 100, 1));
        processes.add(new Process("P4",  "NeuralNetTrain",  200000, 150, 4));
        processes.add(new Process("P5",  "FileEncrypt",      45000, 200, 2));
        processes.add(new Process("P6",  "RayTracing",      180000, 250, 5));
        processes.add(new Process("P7",  "DataCompress",     60000, 300, 2));
        processes.add(new Process("P8",  "WebCrawl",         25000, 350, 1));
        processes.add(new Process("P9",  "ScientificSim",   150000, 400, 4));
        processes.add(new Process("P10", "ImageRecognition", 95000, 450, 3));

        final double RR_QUANTUM_MS = 20.0;

        // Print setup
        printSection("GRID CPU RESOURCES");
        printCpuTable(cpus);
        printSection("PROCESS WORKLOAD");
        printProcessTable(processes);

        //  Run all algorithms on all CPUs
        Map<String, List<SchedulingResult>> allResults = new LinkedHashMap<>();
        for (CpuResource cpu : cpus) {
            allResults.put("FCFS_"+cpu.id, Collections.singletonList(runFCFS(cpu, processes)));
            allResults.put("SJF_" +cpu.id, Collections.singletonList(runSJF (cpu, processes)));
            allResults.put("RR_"  +cpu.id, Collections.singletonList(
                    runRoundRobin(cpu, processes, RR_QUANTUM_MS)));
        }

        // Detailed results
        printSection("DETAILED SCHEDULING RESULTS — FCFS");
        for (CpuResource cpu : cpus)
            printSchedulingDetail(allResults.get("FCFS_"+cpu.id).get(0));

        printSection("DETAILED SCHEDULING RESULTS — SJF");
        for (CpuResource cpu : cpus)
            printSchedulingDetail(allResults.get("SJF_"+cpu.id).get(0));

        printSection("DETAILED SCHEDULING RESULTS — ROUND ROBIN (quantum="+(int)RR_QUANTUM_MS+"ms)");
        for (CpuResource cpu : cpus)
            printSchedulingDetail(allResults.get("RR_"+cpu.id).get(0));

        // Analysis sections
        printComparisonMatrix(allResults, cpus);
        printUtilizationChart(allResults, cpus);
        printScalabilityAnalysis(allResults, cpus);
        printIdleSummary(cpus);
        printWinner(allResults, cpus);

        // Done
        printSection("SIMULATION COMPLETE");
        System.out.println(BOLD+GREEN+
                "  Completed: "+cpus.size()+" CPUs  |  "+
                processes.size()+" processes  |  3 algorithms  |  "+
                (cpus.size()*3)+" total runs"+RESET);
        System.out.println();
    }
}