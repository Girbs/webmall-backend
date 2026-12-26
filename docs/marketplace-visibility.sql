-- Read-only PostgreSQL diagnostic for an authorized administrator.
-- Replace NULL with the merchant company ID. No rows are returned until selected.
WITH merchant AS (SELECT CAST(NULL AS bigint) AS id),
spent AS (
    SELECT company_id, stock_id, sum(quantity) AS qty
    FROM lot_outflow WHERE company_id = (SELECT id FROM merchant)
    GROUP BY company_id, stock_id
), lots AS (
    SELECT l.product_id, l.quantity_received - coalesce(s.qty, 0) AS qty,
           b.status = 'ACTIVE' AS active_branch,
           EXISTS (SELECT 1 FROM stock_count sc WHERE sc.company_id = l.company_id
                   AND sc.branch_id = b.id AND sc.status = 'OPEN') AS counting
    FROM reception_line l
    JOIN reception r ON r.id=l.reception_id AND r.company_id=l.company_id AND r.branch_id=l.branch_id
    JOIN branch b ON b.id=l.branch_id AND b.company_id=l.company_id
    LEFT JOIN spent s ON s.company_id=l.company_id AND s.stock_id=l.id
    WHERE l.company_id=(SELECT id FROM merchant) AND r.status='POSTED'
), stock AS (
    SELECT product_id, count(*) AS posted_lines,
           sum(qty) FILTER (WHERE active_branch AND NOT counting) AS available,
           bool_or(counting AND active_branch) AS has_open_count
    FROM lots GROUP BY product_id
)
SELECT p.id, p.sku, p.name, coalesce(stock.available, 0) AS sellable,
       concat_ws(', ',
           CASE WHEN c.status <> 'ACTIVE' THEN 'Inactive company' END,
           CASE WHEN NOT c.sells_online THEN 'Online store disabled' END,
           CASE WHEN NOT c.storefront_published THEN 'Unpublished storefront' END,
           CASE WHEN c.storefront_slug IS NULL THEN 'Missing storefront address' END,
           CASE WHEN p.status <> 'ACTIVE' THEN 'Inactive product' END,
           CASE WHEN NOT p.online THEN 'Online channel disabled' END,
           CASE WHEN coalesce(p.sale_price,0)<=0 THEN 'Missing positive price' END,
           CASE WHEN stock.posted_lines IS NULL THEN 'No posted receipts'
                WHEN coalesce(stock.available,0)<=0 THEN
                  CASE WHEN stock.has_open_count THEN 'No sellable stock outside open counts'
                       ELSE 'No sellable stock in active branches' END END
       ) AS blockers
FROM product p JOIN company c ON c.id=p.company_id
LEFT JOIN stock ON stock.product_id=p.id
WHERE p.company_id=(SELECT id FROM merchant)
ORDER BY p.id;
