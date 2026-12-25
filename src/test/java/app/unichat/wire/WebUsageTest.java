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
                    if (!r.getKey().getName().equals(owner)) continue;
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
}
