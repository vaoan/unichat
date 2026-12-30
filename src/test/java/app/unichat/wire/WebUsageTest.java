package app.unichat.wire;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.domain.JavaMethodCall;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import java.io.IOException;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * What each window uses of the core, written down beside the contract ({@code docs/protocol}) and held to it: a
 * method a window calls that the contract doesn't have is a window doing something the protocol can't carry.
 * {@code -Dunichat.writeUses=true} writes the lists again.
 */
class WebUsageTest {
    private static final Path WEB = Path.of("src/main/resources/app/unichat/wire/web");
    static final Path USES_WEB = Path.of("docs/protocol/uses-web.txt");
    static final Path USES_JAVA = Path.of("docs/protocol/uses-java.txt");
    static final Path USES_SLINT = Path.of("docs/protocol/uses-slint.txt");
    private static final Path SLINT = Path.of("rust/slint-window/src");
    // The Slint window calls the core only as wire.call("role", "method", …) (rust/slint-window/src/wire.rs).
    private static final Pattern SLINT_CALL = Pattern.compile("\\.call\\(\\s*\"([a-z][A-Za-z]*)\",\\s*\"([a-z][A-Za-z]*)\"");
    private static final Pattern ANY_CALL = Pattern.compile("\\.call\\((?!\\))"); // ureq's own call() takes nothing
    private static final Pattern IMPORTS = Pattern.compile("import\\s*\\{([^}]*)}\\s*from\\s*'(?:\\./|(?:\\.\\./)+)contract\\.js'"); // from any folder's depth
    private static final Pattern ROLE_METHOD = Pattern.compile("\\b([a-z][A-Za-z]*)_([a-z][A-Za-z]*)\\b");
    private static final JsonNode CONTRACT = contract();

    private static JsonNode contract() {
        try {
            return new ObjectMapper().readTree(Files.readString(Path.of(Contract.FILE), StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static boolean inContract(String role, String method) {
        return CONTRACT.path("roles").path(role).has(method);
    }

    /** Each line of {@code uses} is in the contract, and the list is the one committed (or written, when asked). */
    private static void held(Path file, java.util.Set<String> uses, List<String> missing) throws IOException {
        assertEquals(List.of(), missing, "used but not in the contract");
        String text = String.join("\n", new TreeSet<>(uses)) + "\n";
        if (Boolean.getBoolean("unichat.writeUses")) Files.writeString(file, text, StandardCharsets.UTF_8);
        assertEquals(text, Files.exists(file) ? Files.readString(file, StandardCharsets.UTF_8) : "",
                "What a window uses changed: run this test with -Dunichat.writeUses=true and commit " + file);
    }

    @Test
    void everyMethodTheWebWindowCallsIsInTheContract() throws Exception {
        java.util.Set<String> uses = new TreeSet<>();
        List<String> missing = new ArrayList<>();
        try (Stream<Path> all = Files.walk(WEB)) {
            for (Path p : all.filter(f -> f.toString().endsWith(".js") && !f.startsWith(WEB.resolve("vendor"))
                    && !f.equals(WEB.resolve("contract.js"))).toList()) {
                Matcher imports = IMPORTS.matcher(Files.readString(p, StandardCharsets.UTF_8));
                while (imports.find()) {
                    Matcher named = ROLE_METHOD.matcher(imports.group(1));
                    while (named.find()) {
                        uses.add(named.group(1) + "." + named.group(2));
                        if (!inContract(named.group(1), named.group(2))) missing.add(named.group());
                    }
                }
            }
        }
        held(USES_WEB, uses, missing);
    }

    /** Every role method the Slint window calls is in the contract, and every call it makes names its role and method. */
    @Test
    void everyMethodTheSlintWindowCallsIsInTheContract() throws Exception {
        java.util.Set<String> uses = new TreeSet<>();
        List<String> missing = new ArrayList<>();
        try (Stream<Path> all = Files.walk(SLINT)) {
            for (Path p : all.filter(f -> f.toString().endsWith(".rs")).toList()) {
                String code = Files.readString(p, StandardCharsets.UTF_8);
                Matcher called = SLINT_CALL.matcher(code);
                long named = 0;
                while (called.find()) {
                    named++;
                    uses.add(called.group(1) + "." + called.group(2));
                    if (!inContract(called.group(1), called.group(2))) missing.add(called.group(1) + "_" + called.group(2) + " (" + p.getFileName() + ")");
                }
                assertEquals(ANY_CALL.matcher(code).results().count(), named, p + ": a call to the core names its role and method as text");
            }
        }
        held(USES_SLINT, uses, missing);
    }

    @Test
    void theJavaWindowsUseIsInTheContract() throws Exception {
        Map<Class<?>, String> roles = new java.util.LinkedHashMap<>();
        Contract.served().forEach((name, role) -> roles.putIfAbsent(role.type(), name));
        JavaClasses ui = new ClassFileImporter() // NOPMD: LooseCoupling, ArchUnit's own type for what it imported
                .withImportOption(new ImportOption.DoNotIncludeTests()).importPackages("app.unichat.ui");
        java.util.Set<String> uses = new TreeSet<>();
        List<String> missing = new ArrayList<>();
        for (var c : ui) {
            // Called, or handed on as a method reference (signIns::back): both are the window using the method.
            List<com.tngtech.archunit.core.domain.AccessTarget.MethodCallTarget> targets = new ArrayList<>();
            for (JavaMethodCall call : c.getMethodCallsFromSelf()) targets.add(call.getTarget());
            List<com.tngtech.archunit.core.domain.AccessTarget.MethodReferenceTarget> refs = new ArrayList<>();
            for (var ref : c.getMethodReferencesFromSelf()) refs.add(ref.getTarget());
            List<com.tngtech.archunit.core.domain.AccessTarget.CodeUnitAccessTarget> all = new ArrayList<>(targets);
            all.addAll(refs);
            for (var call : all) {
                String owner = call.getOwner().getName();
                for (Map.Entry<Class<?>, String> r : roles.entrySet()) {
                    // The role's type, or one of the app's it extends (ChatService's MediaSource): a call through either is a use.
                    boolean through = owner.startsWith("app.unichat.") && call.getOwner().isAssignableFrom(r.getKey());
                    if (!r.getKey().getName().equals(owner) && !through) continue;
                    String method = call.getName();
                    Method m = java.util.Arrays.stream(r.getKey().getMethods()).filter(x -> x.getName().equals(method)).findFirst().orElse(null);
                    if (m == null || java.lang.reflect.Modifier.isStatic(m.getModifiers()) || m.getDeclaringClass() == Object.class) continue;
                    if (NeverServed.to(r.getKey(), m)) continue;
                    uses.add(r.getValue() + "." + method);
                    if (!inContract(r.getValue(), method)) missing.add(r.getValue() + "." + method + " (" + c.getSimpleName() + ")");
                }
            }
        }
        held(USES_JAVA, uses, missing);
    }

    /**
     * Every role served is one a window uses: the core's own machinery (the AI's prompts and programs, the learned style,
     * the raw stores behind the settings' pages) was served to every token holder beside the window roles that check what
     * a window asks, and no window called it (2026-12-27: sixteen roles). What only the core uses is {@code @CoreOnly}.
     */
    @Test
    void everyRoleServedIsOneAWindowUses() throws IOException {
        java.util.Set<String> used = new TreeSet<>();
        for (Path p : List.of(USES_JAVA, USES_WEB, USES_SLINT)) {
            for (String line : Files.readAllLines(p, StandardCharsets.UTF_8)) {
                if (line.contains(".")) used.add(line.substring(0, line.indexOf('.')));
            }
        }
        List<String> unused = new ArrayList<>();
        CONTRACT.path("roles").fieldNames().forEachRemaining(role -> {
            if (!used.contains(role)) unused.add(role);
        });
        assertEquals(List.of(), unused, "served, and no window uses it: @CoreOnly on its interface, or a window's use");
    }
}
