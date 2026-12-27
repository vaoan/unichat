package app.unichat.support;

import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;

/**
 * The command that started this program (the app's launcher, or a {@code java} line from sources), and the same one
 * with other arguments: how Unichat starts itself again ({@code Recovery}) and how the core starts its window.
 */
public final class SelfCommand {
    /** The JVM's options that take the next argument as their value. */
    private static final Set<String> WITH_VALUE = Set.of("-cp", "-classpath", "--class-path", "-p", "--module-path",
            "--upgrade-module-path", "--add-modules", "--add-opens", "--add-exports", "--add-reads", "--patch-module",
            "--limit-modules", "--source");

    private SelfCommand() {}

    /** Whether {@code program} is a {@code java} binary: its arguments are a java line's, not the app's alone. */
    public static boolean java(String program) {
        String name = program.substring(Math.max(program.lastIndexOf('/'), program.lastIndexOf('\\')) + 1);
        return "java".equals(name) || "java.exe".equals(name);
    }

    /** This program as it was started, the program first; empty when the system doesn't say. */
    public static List<String> current() {
        ProcessHandle.Info info = ProcessHandle.current().info();
        if (info.command().isEmpty()) return List.of();
        String program = info.command().orElseThrow();
        List<String> args = info.arguments().map(Arrays::asList).orElseGet(() -> javaLine(program,
                ManagementFactory.getRuntimeMXBean().getInputArguments(), System.getProperty("java.class.path", ""),
                System.getProperty("sun.java.command", "")));
        List<String> c = new ArrayList<>();
        c.add(program);
        c.addAll(args);
        return c;
    }

    /**
     * {@code command} (the program first) with {@code appArgs} in place of the app's own: a java line keeps its
     * options and its main class (or {@code -jar} and the jar), a launcher keeps only itself. Each part stays one
     * argument, spaces and all: it goes to a {@code ProcessBuilder}, never a shell.
     */
    public static List<String> withArguments(List<String> command, List<String> appArgs) {
        List<String> c = new ArrayList<>();
        c.add(command.getFirst());
        if (java(command.getFirst())) {
            for (int i = 1; i < command.size(); i++) {
                String a = command.get(i);
                c.add(a);
                if ("-jar".equals(a) && i + 1 < command.size()) {
                    c.add(command.get(i + 1));
                    break;
                }
                if (WITH_VALUE.contains(a) && i + 1 < command.size()) {
                    c.add(command.get(++i));
                } else if (!a.startsWith("-")) {
                    break; // the main class: what follows is the app's
                }
            }
        }
        c.addAll(appArgs);
        return c;
    }

    /**
     * {@code command} with the app's launcher {@code name} beside its program in place of it (the core and the window
     * are two launchers of one app, each with its JVM's options: packaging/core-launcher.properties), {@code .exe} on
     * Windows; {@code command} as it is when there's no such launcher (a package from before it) or it's a java line.
     */
    public static List<String> launcher(List<String> command, String name) {
        if (command.isEmpty() || java(command.getFirst())) return command;
        Path program = Path.of(command.getFirst());
        Path dir = program.getParent();
        if (dir == null) return command;
        Path other = dir.resolve(program.getFileName().toString().endsWith(".exe") ? name + ".exe" : name);
        if (!Files.isRegularFile(other)) return command;
        List<String> c = new ArrayList<>(command);
        c.set(0, other.toString());
        return c;
    }

    /** The app's other program from {@code command}: its {@link #launcher(List, String) launcher} {@code name}, with {@code argument}. */
    public static List<String> otherProgram(List<String> command, String name, String argument) {
        return withArguments(launcher(command, name), List.of(argument));
    }

    /**
     * A java line's arguments rebuilt from the JVM itself, for when the system gives none: Linux gave none for a long
     * one (a class path of a few hundred jars), and the restart ran {@code java --unichat-after=…}, which the JVM
     * refused. Its options, the class path, then the main class (or {@code -jar} and the jar) and its arguments as
     * {@code sun.java.command} has them. Nothing for a launcher: its arguments aren't a java line's.
     */
    public static List<String> javaLine(String program, List<String> jvmOptions, String classPath, String javaCommand) {
        if (!java(program)) return List.of();
        List<String> main = List.of(javaCommand.strip().split(" +"));
        List<String> c = new ArrayList<>(jvmOptions);
        if (main.getFirst().endsWith(".jar")) {
            c.add("-jar");
        } else {
            c.add("-cp");
            c.add(classPath);
        }
        c.addAll(main);
        return c;
    }
}
