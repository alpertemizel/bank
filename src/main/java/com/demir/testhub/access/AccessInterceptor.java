package com.demir.testhub.access;

import com.demir.testhub.common.BadRequestException;
import com.demir.testhub.common.ForbiddenException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.HandlerMapping;

import java.lang.annotation.Annotation;
import java.lang.reflect.AnnotatedElement;
import java.util.List;
import java.util.Map;

/**
 * Her istekte, controller metodu çalışmadan önce o metodun yetki anotasyonunu uygular.
 *
 * Interceptor (araya giren): Spring MVC'de "hangi metot çalışacak?" belli olduktan sonra, metot çalışmadan önce
 * çağrılır. Filtreden farkı bu; filtre hangi controller metodunun seçildiğini bilmez.
 *
 * Varsayılan KAPALI: anotasyonu olmayan uç 403 verir. Yeni bir uç yazıp yetkisini unutursak herkese açık kalmaz.
 */
@Component
public class AccessInterceptor implements HandlerInterceptor {

    private static final String APPLICATION_PACKAGE = "com.demir.testhub";
    private static final List<Class<? extends Annotation>> RULES = List.of(
            RequiresPermission.class, RequiresSystemAdmin.class, SignedIn.class, PublicEndpoint.class);

    private final AccessService accessService;

    public AccessInterceptor(AccessService accessService) {
        this.accessService = accessService;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        // Spring'in kendi uçları (ör. hata sayfası) ve bulunamayan adresler (404) bizim kurallarımızın dışında.
        if (!(handler instanceof HandlerMethod method)
                || !method.getBeanType().getPackageName().startsWith(APPLICATION_PACKAGE)) {
            return true;
        }
        Annotation rule = ruleOf(method);
        if (rule == null) {
            throw new ForbiddenException("Bu uç için yetki kuralı tanımlanmamış");
        }
        if (rule instanceof PublicEndpoint) {
            return true;
        }
        SignedInUser user = accessService.user();
        if (user.mustChangePassword() && !(rule instanceof SignedIn signedIn && signedIn.beforePasswordChange())) {
            throw new ForbiddenException("Devam etmeden önce şifrenizi değiştirmeniz gerekiyor");
        }
        if (rule instanceof RequiresSystemAdmin && (!user.admin() || user.viaToken())) {
            throw new ForbiddenException("Bu işlemi yalnızca sistem yöneticisi yapabilir");
        }
        if (rule instanceof SignedIn signedIn && !signedIn.token() && user.viaToken()) {
            throw new ForbiddenException("Bu işlem erişim anahtarıyla yapılamaz; tarayıcıdan giriş yapın");
        }
        if (rule instanceof RequiresPermission required) {
            Long id = required.on() == AccessTarget.ANY_PROJECT ? null : idOf(request, required.on());
            accessService.require(required.on(), id, required.value());
        }
        return true;
    }

    /** Önce metottaki, yoksa sınıftaki kural; hiçbiri yoksa null. */
    static Annotation ruleOf(HandlerMethod method) {
        for (AnnotatedElement element : List.of(method.getMethod(), method.getBeanType())) {
            for (Class<? extends Annotation> type : RULES) {
                Annotation found = AnnotatedElementUtils.findMergedAnnotation(element, type);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    @SuppressWarnings("unchecked")
    private static Long idOf(HttpServletRequest request, AccessTarget target) {
        var variables = (Map<String, String>) request.getAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE);
        String value = target == AccessTarget.PROJECT && variables.containsKey("projectId")
                ? variables.get("projectId") : variables.get("id");
        // Yalnızca düz rakam: Spring "0x2B" gibi yazımları da sayıya çevirebilir. Burada reddetmezsek denetlenen
        // numara ile controller'ın kullandığı numara farklı olabilirdi.
        if (value == null || !value.matches("[0-9]{1,18}")) {
            throw new BadRequestException("Geçersiz numara: " + value);
        }
        return Long.valueOf(value);
    }
}
