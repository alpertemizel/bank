package com.demir.testhub.environment;

import com.demir.testhub.variable.EnvironmentValues;
import com.demir.testhub.variable.VariableRef;

import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * Bir çalıştırmada bir proje için seçilen ortamın, çalıştırma anındaki hali. Çalıştırmanın anlık görüntüsünün
 * parçası (bkz. testrun.RunSnapshot, V24).
 *
 * Sırların DEĞERİ yok: kimlik bilgisi yalnızca maskeli özetiyle (ekrandaki ortam listesinin gösterdiği kadar),
 * gizli değişkenler yalnızca adlarıyla yer alır.
 *
 * @param environmentId ortamın kimliği; ortam sonradan silinse de kopyada kalır
 * @param variables     çalıştırmanın kullandığı ortam değişkenleri ({{env.x}} / {{secret.x}} ile başvurulanlar),
 *                      ada göre sıralı. Gizli olanın değeri null. Kullanılmayan değişkenler yazılmaz: kopya "bu
 *                      çalıştırma neyle çalıştı?" sorusunu yanıtlar, ilgisiz bir değişkenin değişmesi fark sayılmaz.
 */
public record EnvironmentSnapshot(
        Long projectId,
        String projectName,
        Long environmentId,
        String name,
        String baseUrl,
        CredentialSummary credential,
        List<EnvironmentResponse.Variable> variables
) {

    /**
     * @param selected seçilen ortam (motorun isteği gönderdiği nesnenin aynısı)
     * @param values   ortamın çalıştırmada kullanılan değişken değerleri (motorun kullandığının aynısı)
     * @param refs     bu projenin testlerindeki {{env.x}} / {{secret.x}} başvuruları
     */
    public static EnvironmentSnapshot of(ProjectEnvironment selected, EnvironmentValues values,
                                         Collection<VariableRef> refs) {
        List<EnvironmentResponse.Variable> used = refs.stream()
                .map(ref -> switch (ref.kind()) {
                    case ENV -> new EnvironmentResponse.Variable(ref.name(), false, values.plain().get(ref.name()));
                    // Gizli değerin kendisi asla yazılmaz; yalnızca "bu çalıştırma şu sırrı kullandı" bilgisi.
                    case SECRET -> new EnvironmentResponse.Variable(ref.name(), true, null);
                    default -> null;
                })
                .filter(Objects::nonNull)
                .distinct()
                .sorted(Comparator.comparing(EnvironmentResponse.Variable::name, String.CASE_INSENSITIVE_ORDER))
                .toList();
        Environment environment = selected.environment();
        return new EnvironmentSnapshot(selected.projectId(), selected.projectName(), environment.getId(),
                environment.getName(), environment.getBaseUrl(), CredentialSummary.from(environment), used);
    }
}
