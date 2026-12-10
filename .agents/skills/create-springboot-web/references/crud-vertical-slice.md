# CRUD vertical slice — checklist

Model: **Product**. To add an entity `Supplier` (`supplierId`, `code`, `name`…), copy each Product file listed below, rename, and adapt. Tick every row; a missing row is the usual cause of a broken page or test.

Backend paths are relative to `src/main/java/org/rd/fullstack/springbooteda/`.

## 1. Database

| # | File | Action |
|---|---|---|
| 1 | `src/main/resources/schema.sql` | Add `DROP TABLE IF EXISTS SUPPLIER;` (in dependency order, child tables first) and `CREATE TABLE SUPPLIER (...)` with `VERSION`, identity PK `SUPPLIER_ID`, unique business key. Imitate `PRODUCT`. |
| 2 | `src/test/resources/schema.sql` | Same change — the two files must stay identical for shared tables. |
| 3 | `config/DatabaseConfig.java` | Optional demo rows (`supplierRepository.save(...)`). Skip if the user did not ask for demo data. |

## 2. Backend

| # | File (model → new) | Notes |
|---|---|---|
| 4 | `dto/Product.java` → `dto/Supplier.java` | `@Entity`, `@Table`, `@Version`, `@Id @GeneratedValue(IDENTITY)`, no-arg constructor, getters/setters, `toString`. Add Bean Validation constraints (`@NotBlank`, `@Size`, `@PositiveOrZero`…) for new code. |
| 5 | `dao/ProductRepository.java` → `dao/SupplierRepository.java` | `JpaRepository<Supplier, Long>` + finder used by the search field (`findByCodeContaining`). |
| 6 | `controller/ProductController.java` → `controller/SupplierController.java` | Extends `AbstractCrudController<Supplier, Long>`; `@RequestMapping("/api")`; plural path `/suppliers`; use `@PreAuthorize("hasRole('ROLE_SELECT')")` for reads, `ROLE_INSERT` for create, `ROLE_UPDATE` for update and `ROLE_DELETE` for delete; OpenAPI `@Operation`/`@ApiResponses`; `@Valid @RequestBody` on POST/PUT. The `applyUpdate` lambda copies the mutable fields only. |
| 7 | `controller/RestExceptionAdvice.java` | Only once in the project: add a `MethodArgumentNotValidException` handler returning 400, because the catch-all `Exception` handler would otherwise return 500. |

If the entity has a business rule (stock check, state transition, calculation, cross-entity update), stop: use the *business capability* style from `AGENTS.md` (`srv/SupplierSrv` + `SupplierView`/`SupplierRequest` records) instead of putting the rule in the controller.

## 3. Frontend (`src/frontend/app/`)

| # | File (model → new) | Notes |
|---|---|---|
| 8 | `types/Product.ts` → `types/Supplier.ts` | Mirrors the JSON of the entity; id is `number \| null`; money as `Decimal`. |
| 9 | `services/ProductService.ts` → `services/SupplierService.ts` | Uses `apiClient()` from `HTTPService`; `endpoint = "/suppliers"`; `getAll`, `get`, `findByCode`, `create`, `update`, `delete`; export a singleton like the model. |
| 10 | `components/vrd-product-form.vue` → `components/vrd-supplier-form.vue` | Form fields + rules from `composables/useRules.ts`; money with `useCurrencyField`. |
| 11 | `pages/products/index.vue` → `pages/suppliers/index.vue` | List with `useCrudListPage`, row navigation with `useEntityNavigation`, delete with `useDeleteConfirm`, money display with `useMoneyFormatter`, messages with `useSnackbar`. |
| 12 | `pages/products/product/add.vue` → `pages/suppliers/supplier/add.vue` | `useCrudCreatePage`. |
| 13 | `pages/products/product/[id].vue` → `pages/suppliers/supplier/[id].vue` | `useCrudDetailPage`. |
| 14 | `layouts/default.vue` | Add `{ id: "suppliers", title: "layout.suppliers", icon: "mdi-…", to: "/suppliers" }` under the `db` group of `menuItems`. |
| 15 | `../i18n/lang/fr_CA.json` | `layout.suppliers` + a `supplier` block (fields + `title.add`/`title.edit`) + any message keys, imitating `product`. |
| 16 | `../i18n/lang/en_CA.json` | Same keys in English. A key missing in one file shows the raw key in the UI. |

Pages delegate all HTTP calls to the service; no business logic in Vue components.

## 4. Tests

| # | File | Cases |
|---|---|---|
| 17 | `src/test/java/.../T8<NN>0_SupplierController_UT_Tests.java` (next free number in T8xxx) | Copy `T8200_ProductController_UT_Tests` (extends `AbstractMVC`, uses `CST_JWT_TOKEN`, `@TestMethodOrder`). Cover: create 201, list 200, get 200/404, update 200/404, delete 204/404, **no `Authorization` header → 401**, **invalid body → 400** when validation exists, duplicate business key → 409. |
| 18 | `T1000_DBJPA_UT_Tests` (optional) | Repository finder if it has non-trivial logic. |

## 5. Verify

```text
./mvnw -Dtest=T8<NN>0_SupplierController_UT_Tests test
cd src/frontend && npm run typecheck
```

Then, to see the page in the packaged JAR, delete `src/main/resources/static/app/.jamstack` and run `./mvnw install -DskipTests`.

Report each command and its observed result.
