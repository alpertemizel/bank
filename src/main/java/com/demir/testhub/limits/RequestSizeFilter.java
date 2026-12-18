package com.demir.testhub.limits;

import com.demir.testhub.common.ProblemWriter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * TestHub'a gelen isteklerin gövde boyutu sınırı (payload size limit).
 *
 * Neden? Dosya yüklemenin sınırı var (spring.servlet.multipart), ama JSON gövdeler için Spring/Tomcat'te
 * varsayılan bir sınır yok: biri 500MB'lık bir JSON gönderirse Jackson hepsini belleğe okumaya çalışır ve
 * uygulama bellek yetersizliğinden çökebilir. Alanlardaki @Size sınırları buna yetmez, çünkü onlar
 * gövde zaten okunduktan SONRA çalışır.
 *
 * Filter (filtre): istek controller'a ulaşmadan önce araya giren katman. Gövdeyi okumadan, yalnızca
 * Content-Length başlığına (istemcinin bildirdiği gövde boyutu) bakarak kararı verir; böylece büyük
 * gövde hiç okunmaz. OncePerRequestFilter: Spring'in "her istekte tam bir kez çalış" garantisi veren taban sınıfı.
 *
 * Boyutunu baştan söylemeyen istek (Transfer-Encoding: chunked, gövde parça parça gelir) sınırı dolanabilirdi;
 * bu yüzden onları 411 Length Required ile reddediyoruz. Tarayıcı ve arayüzümüz hep Content-Length gönderir.
 */
@Component
public class RequestSizeFilter extends OncePerRequestFilter {

    private final long maxBytes;
    private final ProblemWriter problemWriter;

    public RequestSizeFilter(LimitProperties properties, ProblemWriter problemWriter) {
        this.maxBytes = properties.maxRequestSize().toBytes();
        this.problemWriter = problemWriter;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        long length = request.getContentLengthLong();  // bilinmiyorsa -1
        if (length > maxBytes) {
            problemWriter.write(response, HttpStatus.CONTENT_TOO_LARGE,
                    "İstek gövdesi çok büyük: en fazla " + (maxBytes / 1024) + " KB gönderilebilir.");
            return;
        }
        if (length < 0 && request.getHeader("Transfer-Encoding") != null) {
            problemWriter.write(response, HttpStatus.LENGTH_REQUIRED, "İstek gövdesinin boyutu (Content-Length) belirtilmeli.");
            return;
        }
        chain.doFilter(request, response);
    }
}
