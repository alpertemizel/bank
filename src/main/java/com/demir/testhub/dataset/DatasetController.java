package com.demir.testhub.dataset;

import com.demir.testhub.access.AccessTarget;
import com.demir.testhub.access.Permission;
import com.demir.testhub.access.RequiresPermission;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.net.URI;
import java.util.List;

/**
 * Veri setleri projelerden bağımsız (senaryolar gibi): /api/datasets
 * İçe aktarma önizlemesi: POST /api/datasets/parse (kaydetmez)
 */
@RestController
@RequiresPermission(value = Permission.EDIT, on = AccessTarget.DATASET)
@RequestMapping("/api/datasets")
public class DatasetController {

    private final DatasetService datasetService;

    public DatasetController(DatasetService datasetService) {
        this.datasetService = datasetService;
    }

    @RequiresPermission(value = Permission.VIEW, on = AccessTarget.ANY_PROJECT)
    @GetMapping
    public List<DatasetSummary> list() {
        return datasetService.findAll();
    }

    @RequiresPermission(value = Permission.VIEW, on = AccessTarget.ANY_PROJECT)
    @GetMapping("/{id}")
    public DatasetResponse get(@PathVariable Long id) {
        return datasetService.findById(id);
    }

    @RequiresPermission(value = Permission.EDIT, on = AccessTarget.ANY_PROJECT)
    @PostMapping
    public ResponseEntity<DatasetResponse> create(@Valid @RequestBody DatasetRequest request) {
        DatasetResponse created = datasetService.create(request);
        URI location = ServletUriComponentsBuilder.fromCurrentRequest()
                .path("/{id}")
                .buildAndExpand(created.id())
                .toUri();
        return ResponseEntity.created(location).body(created);
    }

    @PutMapping("/{id}")
    public DatasetResponse update(@PathVariable Long id, @Valid @RequestBody DatasetRequest request) {
        return datasetService.update(id, request);
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable Long id) {
        datasetService.delete(id);
        return ResponseEntity.noContent().build();
    }

    /**
     * CSV/JSON metnini tabloya çevirir, KAYDETMEZ.
     * İstek: {"format": "CSV", "content": "amount;currency\n1000;KGS\n0;KGS"}
     * Yanıt: {"columns": ["amount", "currency"], "rows": [{"amount": "1000", "currency": "KGS"}, ...]}
     */
    @RequiresPermission(value = Permission.EDIT, on = AccessTarget.ANY_PROJECT)
    @PostMapping("/parse")
    public DatasetContent parse(@Valid @RequestBody DatasetParseRequest request) {
        return datasetService.parse(request);
    }
}
