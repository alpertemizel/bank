package com.demir.testhub.expression;

import com.demir.testhub.access.SignedIn;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Formül yazarken canlı sözdizimi denetimi: POST /api/expressions/check
 *
 * Formül yalnızca AYRIŞTIRILIR (parse), hesaplanmaz ve hiçbir şey kaydedilmez; değişkenlerin değeri sorulmaz.
 * Ekran kullanıcı yazmayı bıraktıktan kısa süre sonra (debounce) çağırır ve sonucu kutunun altında gösterir:
 * "12. karakterde: eşitlik için == yazın". Kaydederken aynı denetim zaten yapılıyor (400); bu uç, hatayı Kaydet'e
 * basmadan göstermek için.
 *
 * Hata bir HTTP hatası değil, cevabın kendisi: geçersiz formül için de 200 döner (valid: false).
 */
@RestController
@SignedIn
@RequestMapping("/api/expressions")
public class ExpressionController {

    public record CheckRequest(String formula) {
    }

    /**
     * @param valid    formül yazım olarak doğru
     * @param message  hata mesajı (konumuyla, ör. "12. karakterde: ..."); geçerliyse null
     * @param position hatanın formüldeki yeri, 0'dan sayılır; geçerliyse ya da belli bir yeri yoksa null
     */
    public record CheckResponse(boolean valid, String message, Integer position) {
    }

    @PostMapping("/check")
    public CheckResponse check(@RequestBody CheckRequest request) {
        try {
            // Uzunluk sınırı (Expression.MAX_LENGTH) parse içinde: çok uzun metin işlenmeden reddedilir.
            Expression.parse(request.formula() == null ? "" : request.formula());
            return new CheckResponse(true, null, null);
        } catch (ExpressionException e) {
            return new CheckResponse(false, e.getMessage(), e.position());
        }
    }
}
