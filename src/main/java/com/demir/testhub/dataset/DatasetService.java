package com.demir.testhub.dataset;

import com.demir.testhub.audit.AuditAction;
import com.demir.testhub.audit.AuditService;
import com.demir.testhub.audit.AuditTargetType;
import com.demir.testhub.audit.Changes;
import com.demir.testhub.common.BadRequestException;
import com.demir.testhub.common.ConflictException;
import com.demir.testhub.common.NotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Veri seti iş kuralları:
 * - Ad tüm sistemde tekil (409).
 * - Sütun/satır kuralları DatasetRules'ta (ad biçimi, sır olmayan ad, en fazla 50 sütun / 1000 satır).
 * - Bir senaryoya bağlı veri seti silinemez (409): senaryo sessizce bozulmasın.
 * - CSV/JSON içe aktarma (parse) KAYDETMEZ: tabloyu döner, kullanıcı görüp düzeltir, sonra kaydeder.
 *
 * Denetim kaydında projeye bağlanmaz (projectId null): veri seti bir projeye ait değil.
 * Denetim kaydına hücre değerleri yazılmaz; yalnızca sütun adları ve satır sayısı.
 */
@Service
@Transactional
public class DatasetService {

    private final DatasetRepository datasetRepository;
    private final AuditService auditService;
    // Ondalık sayılar double'a değil BigDecimal'e okunur: JSON'daki 10.50 metne "10.50" olarak geçsin,
    // double'ın yuvarlamasıyla "10.5" ya da 0.1+0.2 gibi kayıplar olmasın (para tutarları için önemli).
    // rebuild(): Jackson 3'te mapper'lar değiştirilemez; ayarı değişik bir kopyası böyle üretilir.
    private final JsonMapper jsonMapper;

    public DatasetService(DatasetRepository datasetRepository, AuditService auditService, JsonMapper jsonMapper) {
        this.datasetRepository = datasetRepository;
        this.auditService = auditService;
        this.jsonMapper = jsonMapper.rebuild().enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS).build();
    }

    @Transactional(readOnly = true)
    public List<DatasetSummary> findAll() {
        List<Dataset> datasets = datasetRepository.findAllByOrderByName();
        Map<Long, List<String>> usages = usagesOf(datasets.stream().map(Dataset::getId).toList());
        return datasets.stream()
                .map(d -> new DatasetSummary(d.getId(), d.getName(), d.getDescription(), d.getColumns(),
                        typesOf(d), d.getRows().size(), usages.getOrDefault(d.getId(), List.of()), d.getUpdatedAt()))
                .toList();
    }

    @Transactional(readOnly = true)
    public DatasetResponse findById(Long id) {
        return toResponse(getDataset(id));
    }

    /** Senaryo ekranları için kısa başvurular; bulunamayan id'ler haritada yer almaz. */
    @Transactional(readOnly = true)
    public Map<Long, DatasetRef> refsByIds(Collection<Long> ids) {
        if (ids.isEmpty()) {
            return Map.of();
        }
        return datasetRepository.findAllById(ids).stream()
                .collect(Collectors.toMap(Dataset::getId, DatasetService::toRef));
    }

    /** Çalıştırma için içerik (sütun sırasıyla satırlar). Bulunamazsa 404. */
    @Transactional(readOnly = true)
    public DatasetRows rowsForRun(Long id) {
        Dataset dataset = getDataset(id);
        DatasetContent content = contentOf(dataset);
        return new DatasetRows(dataset.getId(), dataset.getName(), content.columns(), content.columnTypes(),
                content.rows());
    }

    public DatasetResponse create(DatasetRequest request) {
        String name = request.name().trim();
        if (datasetRepository.existsByName(name)) {
            throw new ConflictException("Bu isimde bir veri seti zaten var: " + name);
        }
        Dataset dataset = new Dataset();
        apply(dataset, name, request);
        Dataset saved = datasetRepository.save(dataset);
        auditService.record(null, AuditAction.CREATE, AuditTargetType.DATASET, saved.getId(), name,
                saved.getColumns().size() + " sütun, " + saved.getRows().size() + " satır");
        return toResponse(saved);
    }

    public DatasetResponse update(Long id, DatasetRequest request) {
        Dataset dataset = getDataset(id);
        String name = request.name().trim();
        if (datasetRepository.existsByNameAndIdNot(name, id)) {
            throw new ConflictException("Bu isimde bir veri seti zaten var: " + name);
        }
        String oldName = dataset.getName();
        List<String> oldColumns = List.copyOf(dataset.getColumns());
        String oldTypes = typeLabel(typesOf(dataset));
        int oldRowCount = dataset.getRows().size();
        apply(dataset, name, request);
        String changes = new Changes()
                .add("Ad", oldName, name)
                .add("Sütunlar", oldColumns, dataset.getColumns())
                .add("Sütun türleri", oldTypes, typeLabel(typesOf(dataset)))
                .add("Satır sayısı", oldRowCount, dataset.getRows().size())
                .summary();
        auditService.record(null, AuditAction.UPDATE, AuditTargetType.DATASET, id, name, changes);
        return toResponse(datasetRepository.saveAndFlush(dataset));
    }

    public void delete(Long id) {
        Dataset dataset = getDataset(id);
        List<String> usedBy = usagesOf(List.of(id)).getOrDefault(id, List.of());
        if (!usedBy.isEmpty()) {
            throw new ConflictException("Bu veri seti şu senaryolarda kullanılıyor: " + String.join(", ", usedBy)
                    + ". Önce senaryolardan kaldırın.");
        }
        datasetRepository.delete(dataset);
        auditService.record(null, AuditAction.DELETE, AuditTargetType.DATASET, id, dataset.getName(), null);
    }

    /**
     * CSV ya da JSON metnini tabloya çevirir; kaydetmez. Kurallar kaydetmedekiyle aynı (DatasetRules), böylece
     * hatalı dosya kaydetmeden önce, satır numarasıyla birlikte söylenir.
     */
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public DatasetContent parse(DatasetParseRequest request) {
        return switch (request.format()) {
            case CSV -> parseCsv(request.content());
            case JSON -> parseJson(request.content());
        };
    }

    private DatasetContent parseCsv(String content) {
        List<List<String>> records = CsvReader.read(content);
        if (records.isEmpty()) {
            throw new BadRequestException("CSV boş. İlk satır sütun adları olmalı: amount;currency;expectedCode");
        }
        // Başlıktaki adların kenar boşlukları atılır ("amount ; currency" yaygın bir yazım).
        List<String> columns = records.getFirst().stream().map(String::trim).toList();
        List<Map<String, String>> rows = new ArrayList<>();
        for (int i = 1; i < records.size(); i++) {
            List<String> values = records.get(i);
            if (values.size() > columns.size()) {
                throw new BadRequestException(i + ". veri satırında " + values.size() + " değer var, başlıkta "
                        + columns.size() + " sütun. Tırnaksız bir değerde ayraç karakteri olabilir.");
            }
            Map<String, String> row = new LinkedHashMap<>();
            for (int c = 0; c < values.size(); c++) {
                row.put(columns.get(c), values.get(c));
            }
            rows.add(row);
        }
        // CSV'de tür bilgisi yok: hepsi metin. Kullanıcı ekranda sütunun türünü "Sayı" yapabilir.
        return DatasetRules.normalize(columns, null, rows);
    }

    private DatasetContent parseJson(String content) {
        JsonNode root;
        try {
            root = jsonMapper.readTree(content);
        } catch (JacksonException e) {
            throw new BadRequestException("Geçersiz JSON: " + e.getOriginalMessage());
        }
        if (root == null || !root.isArray()) {
            throw new BadRequestException("JSON bir nesne dizisi olmalı: [{\"amount\": 1000, \"currency\": \"KGS\"}, ...]");
        }
        // Sütunlar: nesnelerde ilk geçtikleri sırayla. Bir nesnede olmayan sütun o satırda boş kalır.
        Set<String> columns = new LinkedHashSet<>();
        // Sütunun türü JSON'daki değerlerden çıkarılır: dolu değerlerin HEPSİ sayıysa NUMBER, hepsi true/false ise
        // BOOLEAN, karışıksa (ya da hiç dolu değer yoksa) TEXT. null değerler türü etkilemez.
        Map<String, ColumnType> types = new LinkedHashMap<>();
        Set<String> mixed = new LinkedHashSet<>();
        List<Map<String, String>> rows = new ArrayList<>();
        for (int i = 0; i < root.size(); i++) {
            JsonNode item = root.get(i);
            int rowNumber = i + 1;
            if (!item.isObject()) {
                throw new BadRequestException("JSON dizisinin " + rowNumber + ". elemanı bir nesne değil.");
            }
            Map<String, String> row = new LinkedHashMap<>();
            for (Map.Entry<String, JsonNode> field : item.properties()) {
                String column = field.getKey();
                columns.add(column);
                row.put(column, text(field.getValue(), rowNumber, column));
                ColumnType type = typeOf(field.getValue());
                if (type != null && types.putIfAbsent(column, type) != null && types.get(column) != type) {
                    mixed.add(column);
                }
            }
            rows.add(row);
        }
        mixed.forEach(column -> types.put(column, ColumnType.TEXT));
        return DatasetRules.normalize(List.copyOf(columns), types, rows);
    }

    /** JSON değerinin sütun türüne katkısı: sayı → NUMBER, true/false → BOOLEAN, metin → TEXT, null → yok. */
    private static ColumnType typeOf(JsonNode value) {
        if (value.isNull()) {
            return null;
        }
        if (value.isNumber()) {
            return ColumnType.NUMBER;
        }
        return value.isBoolean() ? ColumnType.BOOLEAN : ColumnType.TEXT;
    }

    /** Hücre değeri metin olarak: sayı ve true/false yazıldığı gibi, null boş metin. İç içe nesne/dizi olmaz. */
    private static String text(JsonNode value, int rowNumber, String column) {
        if (value.isNull()) {
            return "";
        }
        if (value.isString()) {
            return value.asString();
        }
        if (value.isNumber() || value.isBoolean()) {
            // toString(): değerin JSON yazımı; 1000 → "1000", 10.50 → "10.50", true → "true".
            return value.toString();
        }
        throw new BadRequestException(rowNumber + ". satır, '" + column
                + "': iç içe nesne ya da dizi desteklenmiyor; değerler metin, sayı ya da true/false olmalı.");
    }

    private static void apply(Dataset dataset, String name, DatasetRequest request) {
        dataset.setName(name);
        dataset.setDescription(request.description() == null || request.description().isBlank()
                ? null : request.description().trim());
        dataset.setContent(DatasetRules.normalize(request.columns(), request.columnTypes(), request.rows()));
    }

    /** Senaryo adları, veri seti id'sine göre gruplanmış. */
    private Map<Long, List<String>> usagesOf(Collection<Long> ids) {
        if (ids.isEmpty()) {
            return Map.of();
        }
        return datasetRepository.findUsages(ids).stream()
                .collect(Collectors.groupingBy(DatasetRepository.Usage::getDatasetId,
                        Collectors.mapping(DatasetRepository.Usage::getScenarioName, Collectors.toList())));
    }

    private DatasetResponse toResponse(Dataset dataset) {
        DatasetContent content = contentOf(dataset);
        List<String> usedBy = dataset.getId() == null ? List.of()
                : usagesOf(List.of(dataset.getId())).getOrDefault(dataset.getId(), List.of());
        return new DatasetResponse(dataset.getId(), dataset.getName(), dataset.getDescription(), content.columns(),
                content.columnTypes(), content.rows(), usedBy, dataset.getCreatedAt(), dataset.getUpdatedAt());
    }

    private static DatasetRef toRef(Dataset dataset) {
        return new DatasetRef(dataset.getId(), dataset.getName(), List.copyOf(dataset.getColumns()),
                dataset.getRows().size());
    }

    /**
     * Veritabanından okunan satırları sütun sırasına dizer. JSONB nesne anahtarlarını kendi sırasına koyar
     * (önce kısa anahtarlar); ekranda ve sonuçta sütunlar kaydedildiği sırada görünsün.
     */
    private static DatasetContent contentOf(Dataset dataset) {
        List<String> columns = List.copyOf(dataset.getColumns());
        Function<Map<String, String>, Map<String, String>> ordered = row -> {
            Map<String, String> result = new LinkedHashMap<>();
            columns.forEach(c -> result.put(c, row.getOrDefault(c, "")));
            return result;
        };
        return new DatasetContent(columns, typesOf(dataset), dataset.getRows().stream().map(ordered).toList());
    }

    /**
     * Her sütunun türü, sütun sırasıyla. V19'dan önce kaydedilen veri setlerinde tür yazılı değil ({}): hepsi TEXT.
     * (JSONB'den okunan enum'lar Hibernate'in JSON çevirisiyle ColumnType'a döner.)
     */
    private static Map<String, ColumnType> typesOf(Dataset dataset) {
        Map<String, ColumnType> result = new LinkedHashMap<>();
        dataset.getColumns().forEach(c -> result.put(c, dataset.getColumnTypes().getOrDefault(c, ColumnType.TEXT)));
        return result;
    }

    // Denetim kaydı için yalnızca metin olmayan sütunlar: "amount: NUMBER". Hepsi metinse "hepsi metin".
    private static String typeLabel(Map<String, ColumnType> types) {
        String typed = types.entrySet().stream()
                .filter(e -> e.getValue() != ColumnType.TEXT)
                .map(e -> e.getKey() + ": " + e.getValue())
                .collect(Collectors.joining(", "));
        return typed.isEmpty() ? "hepsi metin" : typed;
    }

    private Dataset getDataset(Long id) {
        return datasetRepository.findById(id)
                .orElseThrow(() -> new NotFoundException("Veri seti bulunamadı: " + id));
    }
}
