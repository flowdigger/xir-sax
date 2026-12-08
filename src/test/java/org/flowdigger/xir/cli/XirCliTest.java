package org.flowdigger.xir.cli;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class XirCliTest {
    @Rule public TemporaryFolder temporary = new TemporaryFolder();
    private final ByteArrayOutputStream out = new ByteArrayOutputStream();
    private final ByteArrayOutputStream err = new ByteArrayOutputStream();

    private int run(String... args) {
        out.reset();
        err.reset();
        try (PrintStream stdout = new PrintStream(out, true, StandardCharsets.UTF_8);
             PrintStream stderr = new PrintStream(err, true, StandardCharsets.UTF_8)) {
            return XirCli.run(args, stdout, stderr);
        }
    }

    @Test
    public void helpAndInvalidOptionsReportErrors() {
        assertEquals(0, run("--help"));
        assertTrue(out.toString(StandardCharsets.UTF_8).contains("xml-to-xir"));
        for (String[] args : List.of(
            new String[] {},
            new String[] {"bad"},
            new String[] {"xml-to-xir", "--unknown"},
            new String[] {"xml-to-xir", "--input"},
            new String[] {"xml-to-xir", "--input", "--output"},
            new String[] {"xml-to-xir", "--input", "a"},
            new String[] {"xml-to-xir", "--input", "", "--output", "b"},
            new String[] {"xml-to-xir", "--input", "a", "--output", ""},
            new String[] {"xml-to-xir", "--input", "a", "--output", "b", "--format", "wrong"},
            new String[] {"xml-to-xir", "--input", "a", "--input", "b"},
            new String[] {"xir-to-xml", "--input", "a", "--output", "b", "--strip-xml-indentation"},
            new String[] {"xml-to-xir", "--input", "a", "--output", "b", "--format", "beautified"},
            new String[] {"xml-to-xir", "--input", "a", "--output", "a"})) {
            assertEquals(1, run(args));
            assertTrue(err.toString(StandardCharsets.UTF_8).startsWith("xir-sax: "));
            assertEquals("", out.toString(StandardCharsets.UTF_8));
        }
    }

    @Test
    public void defaultModePreservesWhitespaceAndExplicitStripRemovesOnlyStructural() throws Exception {
        Path input = temporary.newFile("source.xml").toPath();
        Path xir = temporary.getRoot().toPath().resolve("output.xir");
        Path xml = temporary.getRoot().toPath().resolve("roundtrip.xml");
        String source = "<r>\n  <a> </a>\n  <x xml:space=\"preserve\"> \n <z/> \n </x>"
            + "\n  <m>a <b/> c</m>\n</r>";
        Files.writeString(input, source);
        assertEquals(0, run("xml-to-xir", "--input", input.toString(), "--output", xir.toString()));
        assertEquals(0, run("xir-to-xml", "--input", xir.toString(), "--output", xml.toString()));
        String result = Files.readString(xml);
        assertTrue(result.contains("<r>\n  <a> </a>\n"));
        assertTrue(result.contains("<m>a <b/> c</m>"));
        assertEquals(0, run("xml-to-xir", "--input", input.toString(), "--output", xir.toString(),
            "--strip-xml-indentation", "--ast-format", "--format", "beautified"));
        String formatted = Files.readString(xir);
        assertTrue(formatted.contains("\n  (a \" \")"));
        assertEquals(0, run("xir-to-xml", "--input", xir.toString(), "--output", xml.toString(),
            "--ast-format", "--format", "beautified"));
        result = Files.readString(xml);
        assertTrue(result.contains("<a> </a>"));
        assertTrue(result.contains("<m>a <b/> c</m>"));
        assertTrue(result.contains("xml:space=\"preserve\"> \n <z/> \n </x>"));
    }

    @Test
    public void failuresDoNotOverwriteExistingOutput() throws Exception {
        Path input = temporary.newFile("invalid.xml").toPath();
        Path output = temporary.newFile("existing.xir").toPath();
        Files.writeString(input, "<root>");
        Files.writeString(output, "original");
        assertEquals(1, run("xml-to-xir", "--input", input.toString(), "--output", output.toString()));
        assertEquals("original", Files.readString(output));
        assertFalse(err.toString(StandardCharsets.UTF_8).isBlank());
        assertEquals(1, run("xml-to-xir", "--input", input.toString(), "--output",
            temporary.getRoot().toPath().resolve("missing/out").toString()));
        Path alias = temporary.getRoot().toPath().resolve("alias.xml");
        Files.createLink(alias, input);
        assertEquals(1, run("xml-to-xir", "--input", input.toString(), "--output", alias.toString()));
        assertTrue(err.toString(StandardCharsets.UTF_8).contains("different files"));
        assertEquals(1, run("xml-to-xir", "--input", input.resolveSibling("missing.xml").toString(),
            "--output", output.toString()));
        assertTrue(err.toString(StandardCharsets.UTF_8).contains("Cannot check input and output"));
        assertEquals("original", Files.readString(output));
        Path root = input.getRoot();
        assertEquals(1, run("xml-to-xir", "--input", input.toString(), "--output", root.toString()));
        assertTrue(err.toString(StandardCharsets.UTF_8).contains("filesystem root"));
    }

    @Test
    public void packagedJarReportsRealProcessStatus() throws Exception {
        Path java = Path.of(System.getProperty("java.home"), "bin", "java");
        Path jar = Path.of(System.getProperty("cliJar"));
        List<String> command = new ArrayList<>(List.of(java.toString(), "-jar", jar.toString(), "--help"));
        Process help = new ProcessBuilder(command).redirectErrorStream(true).start();
        String helpOutput = new String(help.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertEquals(0, help.waitFor());
        assertTrue(helpOutput.contains("Usage:"));
        command.set(command.size() - 1, "invalid");
        Process invalid = new ProcessBuilder(command).redirectErrorStream(true).start();
        String errorOutput = new String(invalid.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertEquals(1, invalid.waitFor());
        assertTrue(errorOutput.contains("Expected xml-to-xir"));
    }

    @Test
    public void packagedJarConvertsBothDirections() throws Exception {
        Path java = Path.of(System.getProperty("java.home"), "bin", "java");
        Path jar = Path.of(System.getProperty("cliJar"));
        Path xml = temporary.newFile("source.xml").toPath();
        Path xir = temporary.getRoot().toPath().resolve("output.xir");
        Path result = temporary.getRoot().toPath().resolve("result.xml");
        Files.writeString(xml, "<r><t>Café &amp; XIR</t></r>", StandardCharsets.UTF_8);
        Process toXir = new ProcessBuilder(java.toString(), "-jar", jar.toString(), "xml-to-xir",
            "--input", xml.toString(), "--output", xir.toString(),
            "--format", "beautified", "--ast-format").redirectErrorStream(true).start();
        String firstLog = new String(toXir.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertEquals(firstLog, 0, toXir.waitFor());
        assertTrue(Files.readString(xir).contains("\n  (t"));
        Process toXml = new ProcessBuilder(java.toString(), "-jar", jar.toString(), "xir-to-xml",
            "--input", xir.toString(), "--output", result.toString(), "--ast-format")
            .redirectErrorStream(true).start();
        String secondLog = new String(toXml.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertEquals(secondLog, 0, toXml.waitFor());
        assertTrue(Files.readString(result).contains("<t>Café &amp; XIR</t>"));
    }

    @Test
    public void mainRunsConversionAndPreservesCdataAndSpaceDefaults() throws Exception {
        Path input = temporary.newFile("source.xml").toPath();
        Path xir = temporary.getRoot().toPath().resolve("output.xir");
        Path result = temporary.getRoot().toPath().resolve("output.xml");
        Files.writeString(input, "<r xml:space=\"preserve\"><x xml:space=\"default\">"
            + " <a/> </x><y><![CDATA[ ]]><b/></y></r>");
        XirCli.main(new String[] { "xml-to-xir", "--input", input.toString(), "--output", xir.toString(),
            "--strip-xml-indentation", "--ast-format", "--format", "beautified" });
        assertEquals(0, run("xir-to-xml", "--input", xir.toString(), "--output", result.toString(),
            "--ast-format", "--format", "beautified"));
        String xml = Files.readString(result);
        assertTrue(xml.contains("<y> <b/></y>"));
        assertTrue(xml.contains("xml:space=\"default\">\n"));
    }
}
