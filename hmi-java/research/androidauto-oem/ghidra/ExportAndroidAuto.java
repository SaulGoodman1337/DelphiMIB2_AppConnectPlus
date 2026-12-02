// Export pseudocode for every function recognized by Ghidra.
// @category DelphiResearch
// Offline analysis only. This does not execute or patch the imported binary.
import ghidra.app.script.GhidraScript;
import ghidra.app.decompiler.DecompInterface;
import ghidra.app.decompiler.DecompileResults;
import ghidra.program.model.listing.Function;
import ghidra.program.model.listing.FunctionIterator;
import ghidra.program.model.listing.Instruction;
import ghidra.program.model.listing.InstructionIterator;
import ghidra.program.model.symbol.Reference;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.charset.StandardCharsets;
import java.io.BufferedWriter;

public class ExportAndroidAuto extends GhidraScript {
    private static String clean(String s) {
        return s == null ? "" : s.replace('\t', ' ').replace('\r', ' ').replace('\n', ' ');
    }

    @Override public void run() throws Exception {
        String[] args = getScriptArgs();
        if (args.length != 1) throw new IllegalArgumentException("Expected new output directory");
        Path out = Paths.get(args[0]).toAbsolutePath();
        Files.createDirectory(out);
        DecompInterface dec = new DecompInterface();
        long total = 0, success = 0, failed = 0;
        try {
            dec.toggleCCode(true);
            dec.toggleSyntaxTree(true);
            if (!dec.openProgram(currentProgram))
                throw new IllegalStateException("Decompiler could not open program");
            try (BufferedWriter code = Files.newBufferedWriter(out.resolve("decompiled.c"), StandardCharsets.UTF_8);
                 BufferedWriter index = Files.newBufferedWriter(out.resolve("functions.tsv"), StandardCharsets.UTF_8);
                 BufferedWriter refs = Files.newBufferedWriter(out.resolve("references.tsv"), StandardCharsets.UTF_8);
                 BufferedWriter externals = Files.newBufferedWriter(out.resolve("external-functions.tsv"), StandardCharsets.UTF_8)) {
                refs.write("function\tfrom\tto\ttype\n");
                externals.write("address\tname\n");
                FunctionIterator ext = currentProgram.getFunctionManager().getExternalFunctions();
                while (ext.hasNext()) { Function ef=ext.next(); externals.write(ef.getEntryPoint()+"\t"+clean(ef.getName())+"\n"); }
                code.write("/* Ghidra pseudocode, NOT original C/C++ source. */\n");
                index.write("address\tname\tbody_addresses\tstatus\tdiagnostic\n");
                FunctionIterator it = currentProgram.getFunctionManager().getFunctions(true);
                while (it.hasNext()) {
                    monitor.checkCancelled();
                    Function f = it.next();
                    total++;
                    InstructionIterator ins = currentProgram.getListing().getInstructions(f.getBody(), true);
                    while (ins.hasNext()) {
                        monitor.checkCancelled();
                        Instruction instruction = ins.next();
                        for (Reference ref : instruction.getReferencesFrom()) {
                            refs.write(f.getEntryPoint()+"\t"+ref.getFromAddress()+"\t"+ref.getToAddress()+"\t"+clean(ref.getReferenceType().toString())+"\n");
                        }
                    }
                    DecompileResults result = dec.decompileFunction(f, 90, monitor);
                    monitor.checkCancelled();
                    boolean ok = result.decompileCompleted() && result.getDecompiledFunction() != null;
                    index.write(f.getEntryPoint() + "\t" + clean(f.getName()) + "\t"
                        + f.getBody().getNumAddresses() + "\t" + (ok ? "OK" : "FAILED")
                        + "\t" + clean(result.getErrorMessage()) + "\n");
                    if (ok) {
                        success++;
                        code.write("\n/* Entry: " + f.getEntryPoint() + " */\n");
                        code.write(result.getDecompiledFunction().getC());
                        code.write("\n");
                    } else {
                        failed++;
                    }
                }
            }
            Files.write(out.resolve("coverage.txt"),
                ("Recognized functions: " + total + "\nDecompiled: " + success
                + "\nFailed: " + failed
                + "\nExternal/undiscovered functions not covered. Not reconstructed original source.\n")
                .getBytes(StandardCharsets.UTF_8));
            println("Completed export: " + success + "/" + total);
        } finally {
            dec.dispose();
        }
    }
}
