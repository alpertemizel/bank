package com.demir.testhub.variable;

import java.util.Map;

/**
 * Bir ortamın değişkenleri, çalıştırma için hazır hali: {{env.x}} için düz değerler, {{secret.x}} için ŞİFRESİ
 * ÇÖZÜLMÜŞ gizli değerler. Yalnızca bellekte, çalıştırma süresince durur; hiçbir yanıta ya da kayda yazılmaz
 * (gizli değerler sonuçlarda maskelenir, bkz. VariableContext.secretValues).
 */
public record EnvironmentValues(Map<String, String> plain, Map<String, String> secrets) {

    public static final EnvironmentValues EMPTY = new EnvironmentValues(Map.of(), Map.of());

    public EnvironmentValues {
        plain = Map.copyOf(plain);
        secrets = Map.copyOf(secrets);
    }

    /** Değeri tanımlı mı? env.x yalnızca düz değerlerde, secret.x yalnızca gizlilerde aranır. */
    public boolean defines(VariableRef ref) {
        return switch (ref.kind()) {
            case ENV -> plain.containsKey(ref.name());
            case SECRET -> secrets.containsKey(ref.name());
            default -> true;
        };
    }

    /**
     * Tanımsız bir env/secret başvurusu için açıklama. Kullanıcı gizli değişkeni {{env.x}} diye yazdıysa
     * (ya da tersi) bunu söyler; yalnızca "tanımsız" demek kafa karıştırırdı.
     */
    public String explainMissing(VariableRef ref) {
        if (ref.kind() == VariableRef.Kind.ENV && secrets.containsKey(ref.name())) {
            return "{{" + ref.raw() + "}} (gizli bir değişken; {{secret." + ref.name() + "}} olarak kullanın)";
        }
        if (ref.kind() == VariableRef.Kind.SECRET && plain.containsKey(ref.name())) {
            return "{{" + ref.raw() + "}} (gizli değil; {{env." + ref.name() + "}} olarak kullanın)";
        }
        return "{{" + ref.raw() + "}}";
    }
}
