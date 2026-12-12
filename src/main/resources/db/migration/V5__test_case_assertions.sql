-- Test case'e beklenen sonuçlar (doğrulamalar) ve yanıttan değişken çekme kuralları.
--
-- assertions:  [{"type": "STATUS", "target": null, "operator": "EQUALS", "expected": "200"},
--               {"type": "JSON_PATH", "target": "$.status", "operator": "EQUALS", "expected": "COMPLETED"}]
-- extractions: [{"variable": "paymentId", "source": "JSON_PATH", "expression": "$.id"}]
--
-- Test case ile hep birlikte okunup yazıldıkları ve tek başlarına sorgulanmadıkları için ayrı tablo
-- yerine JSONB sütun. Mevcut testler boş listeyle başlar (DEFAULT).

ALTER TABLE test_case
    ADD COLUMN assertions  JSONB NOT NULL DEFAULT '[]',
    ADD COLUMN extractions JSONB NOT NULL DEFAULT '[]';
