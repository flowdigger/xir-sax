package org.flowdigger.xir.cli;

import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;

/**
 * Command-line XML and XIR document conversion.
 */
public final class XirCli {
    private static final String USAGE = """
        Usage: java -jar xir-sax.jar <xml-to-xir|xir-to-xml> --input <file> --output <file>
               [--format compact|beautified] [--ast-format] [--strip-xml-indentation]
        --ast-format enables AST-style XIR output or AST-mode XIR input.
        --strip-xml-indentation removes whitespace in XML element-only content.
        Beautified XIR output requires --ast-format.
        """;

    private XirCli() { }

    /**
     * Runs the converter and exits nonzero on errors.
     * @param args command-line arguments
     */
    public static void main(String[] args) {
        int status = run(args, System.out, System.err);
        if (status != 0) {
            System.exit(status);
        }
    }

    /**
     * Runs the command without terminating the JVM.
     * @param args command-line arguments
     * @param out help output
     * @param err error output
     * @return zero on success, nonzero on failure
     */
    public static int run(String[] args, PrintStream out, PrintStream err) {
        try {
            if (args.length == 1 && "--help".equals(args[0])) {
                out.print(USAGE);
                return 0;
            }
            Options options = parse(args);
            DocumentConverter.convert(options);
            return 0;
        } catch (Exception e) {
            err.println("xir-sax: " + e.getMessage());
            return 1;
        }
    }

    private static Options parse(String[] args) {
        if (args.length == 0 || !Set.of("xml-to-xir", "xir-to-xml").contains(args[0])) {
            throw new IllegalArgumentException("Expected xml-to-xir or xir-to-xml; use --help for usage");
        }
        String input = null;
        String output = null;
        String format = "compact";
        boolean ast = false;
        boolean strip = false;
        Set<String> seen = new HashSet<>();
        for (int i = 1; i < args.length; i++) {
            String option = args[i];
            if (!seen.add(option)) {
                throw new IllegalArgumentException("Duplicate option: " + option);
            }
            switch (option) {
                case "--input", "--output", "--format" -> {
                    if (++i == args.length || args[i].startsWith("--")) {
                        throw new IllegalArgumentException("Missing value for " + option);
                    }
                    switch (option) {
                        case "--input" -> input = args[i];
                        case "--output" -> output = args[i];
                        default -> format = args[i];
                    }
                }
                case "--ast-format" -> ast = true;
                case "--strip-xml-indentation" -> strip = true;
                default -> throw new IllegalArgumentException("Unknown option: " + option);
            }
        }
        if (input == null || input.isBlank() || output == null || output.isBlank()) {
            throw new IllegalArgumentException("Both --input and --output are required");
        }
        if (!Set.of("compact", "beautified").contains(format)) {
            throw new IllegalArgumentException("Format must be compact or beautified");
        }
        boolean xmlInput = args[0].equals("xml-to-xir");
        if (strip && !xmlInput) {
            throw new IllegalArgumentException("--strip-xml-indentation requires xml-to-xir");
        }
        if (xmlInput && format.equals("beautified") && !ast) {
            throw new IllegalArgumentException("Beautified XIR requires --ast-format");
        }
        Path in = Path.of(input).toAbsolutePath().normalize();
        Path out = Path.of(output).toAbsolutePath().normalize();
        try {
            if (in.equals(out) || (Files.exists(out) && Files.isSameFile(in, out))) {
                throw new IllegalArgumentException("Input and output must be different files");
            }
        } catch (java.io.IOException e) {
            throw new IllegalArgumentException("Cannot check input and output: " + e.getMessage(), e);
        }
        return new Options(in, out, xmlInput, format.equals("beautified"), ast, strip);
    }

    record Options(Path input, Path output, boolean xmlInput, boolean beautified, boolean ast, boolean strip) { }
}
