package com.demir.testhub.rerun;

import jakarta.validation.constraints.Size;

import java.util.Map;

/**
 * Yeniden çalıştırma isteğinin (isteğe bağlı) gövdesi: {"variables": {"token": "..."}}
 *
 * @param variables asıl çalıştırmada girilenlerin üzerine yazılacak değerler. Sır gibi adı olan değişkenler geçmişte
 *                  saklanmadığı için burada yeniden verilmeli.
 */
public record RerunRequest(
        @Size(max = 100, message = "En fazla 100 değişken verilebilir")
        Map<String, String> variables
) {

    public RerunRequest {
        variables = variables == null ? Map.of() : variables;
    }

    // Değişkenlerde token olabilir; otomatik toString() loglara sızdırmasın.
    @Override
    public String toString() {
        return "RerunRequest[variables=" + variables.keySet() + "]";
    }
}
