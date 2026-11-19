package co.unicauca.edu.co.contables.billing.infrastructure.adapters.output.integration;

import co.unicauca.edu.co.contables.accounting.catalogue.accounting.manualnotes.application.AccountingNoteCreationPort;
import co.unicauca.edu.co.contables.accounting.catalogue.accounting.manualnotes.dto.AccountingNoteDetailRequest;
import co.unicauca.edu.co.contables.accounting.catalogue.accounting.manualnotes.dto.AccountingNoteRequest;
import co.unicauca.edu.co.contables.accounting.catalogue.catalogue.application.input.IAccountCatalogueSearchInputPort;
import co.unicauca.edu.co.contables.accounting.catalogue.catalogue.domain.models.AccountCatalogue;
import co.unicauca.edu.co.contables.accounting.catalogue.paymentMethods.domain.model.PaymentMethod;
import co.unicauca.edu.co.contables.accounting.catalogue.paymentMethods.domain.services.IPaymentMethodService;
import co.unicauca.edu.co.contables.accounting.catalogue.taxes.application.input.ITaxSearchInputPort;
import co.unicauca.edu.co.contables.accounting.catalogue.taxes.domain.models.Tax;
import co.unicauca.edu.co.contables.billing.application.ports.output.AccountingEntryPort;
import co.unicauca.edu.co.contables.billing.domain.exception.BillingErrorCode;
import co.unicauca.edu.co.contables.billing.domain.exception.BillingException;
import co.unicauca.edu.co.contables.billing.domain.model.BillingDocument;
import co.unicauca.edu.co.contables.billing.domain.model.DocumentLine;
import co.unicauca.edu.co.contables.billing.domain.model.DocumentStatus;
import co.unicauca.edu.co.contables.billing.domain.model.DocumentType;
import co.unicauca.edu.co.contables.billing.domain.model.TaxComponent;
import co.unicauca.edu.co.contables.billing.domain.model.Withholding;
import co.unicauca.edu.co.contables.inventory.products.application.ports.input.ICategoryServicePort;
import co.unicauca.edu.co.contables.inventory.products.application.ports.input.IProductServicePort;
import co.unicauca.edu.co.contables.inventory.products.application.ports.input.IProductTypeServicePort;
import co.unicauca.edu.co.contables.inventory.products.domain.model.Category;
import co.unicauca.edu.co.contables.inventory.products.domain.model.Product;
import co.unicauca.edu.co.contables.configuration.enterprise.domain.enums.InventoryConfigurationTypeEnum;
import co.unicauca.edu.co.contables.configuration.enterprise.domain.models.Enterprise;
import co.unicauca.edu.co.contables.configuration.enterprise.domain.services.IEnterpriseService;
import co.unicauca.edu.co.contables.configuration.costCenters.domain.services.ICostCenterService;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.HashMap;
import java.util.Map;
import org.springframework.data.domain.PageRequest;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/**
 * Integra la emisión comercial con el puerto de entrada de Notas Contables.
 * El asiento usa cuentas auxiliares configuradas en categoría, impuesto y método de pago;
 * los borradores no pasan por este adaptador.
 */
@Component("billingAccountingEntryAdapter")
public class BillingNoopAccountingEntryAdapter implements AccountingEntryPort {

    private static final String ORIGIN = "billing";
    private static final String RECEIVABLE_ACCOUNT = "13050501";
    private static final String PAYABLE_ACCOUNT = "22050501";
    private static final Pattern ACCOUNT_CODE_LABEL = Pattern.compile("^(\\d+)\\s+-\\s+.+$");

    private final AccountingNoteCreationPort accountingNotes;
    private final IAccountCatalogueSearchInputPort accounts;
    private final ICategoryServicePort categories;
    private final ITaxSearchInputPort taxes;
    private final IPaymentMethodService paymentMethods;
    private final IProductServicePort products;
    private final IProductTypeServicePort productTypes;
    private final IEnterpriseService enterpriseService;
    private final co.unicauca.edu.co.contables.inventory.kardex.application.ports.input.kardex.IKardexQueryPort
            weightedKardex;
    private final co.unicauca.edu.co.contables.inventory.peps.application.ports.input.IKardexQueryPort pepsKardex;
    private final ICostCenterService costCenters;

    public BillingNoopAccountingEntryAdapter(AccountingNoteCreationPort accountingNotes,
            IAccountCatalogueSearchInputPort accounts, ICategoryServicePort categories,
            ITaxSearchInputPort taxes, IPaymentMethodService paymentMethods, IProductServicePort products,
            IProductTypeServicePort productTypes,
            IEnterpriseService enterpriseService,
            co.unicauca.edu.co.contables.inventory.kardex.application.ports.input.kardex.IKardexQueryPort weightedKardex,
            co.unicauca.edu.co.contables.inventory.peps.application.ports.input.IKardexQueryPort pepsKardex,
            ICostCenterService costCenters) {
        this.accountingNotes = accountingNotes;
        this.accounts = accounts;
        this.categories = categories;
        this.taxes = taxes;
        this.paymentMethods = paymentMethods;
        this.products = products;
        this.productTypes = productTypes;
        this.enterpriseService = enterpriseService;
        this.weightedKardex = weightedKardex;
        this.pepsKardex = pepsKardex;
        this.costCenters = costCenters;
    }

    @Override
    public void onEmitted(BillingDocument document) {
        requireStatus(document, DocumentStatus.EMITIDA, "contabilizar");
        List<AccountingNoteDetailRequest> details = new ArrayList<>();
        String thirdParty = document.counterparty() == null ? null : document.counterparty().idNumber();
        List<Tax> activeTaxes = taxes.getActiveTaxes(document.enterpriseId());

        for (DocumentLine line : document.lines()) {
            Long categoryId = productCategoryId(line.productId(), document);
            if (categoryId == null) {
                throw configurationError("El producto " + line.productCode() + " no tiene categoría contable");
            }
            Category category = categories.findById(document.enterpriseId(), categoryId);
            if (category == null || !Objects.equals(category.getEnterpriseId(), document.enterpriseId())) {
                throw configurationError("No se encontró la categoría contable del producto " + line.productCode());
            }
            Long categoryAccountId = categoryAccountId(document.type(), category);
            String accountCode = accountCode(categoryAccountId, document.enterpriseId(), "cuenta de categoría");
            BigDecimal lineAmount = line.subtotal().value();
            switch (document.type()) {
                case SALE_INVOICE, PURCHASE_RETURN -> add(details, accountCode, thirdParty, null,
                        document.type() == DocumentType.SALE_INVOICE ? "Ingreso por venta " : "Devolución de compra ",
                        BigDecimal.ZERO, lineAmount);
                case PURCHASE_INVOICE, SALE_RETURN -> add(details, accountCode, thirdParty, null,
                        document.type() == DocumentType.SALE_RETURN ? "Devolución en ventas " : "Compra ",
                        lineAmount, BigDecimal.ZERO);
            }
            addTaxDetails(details, document, line, category, activeTaxes, thirdParty);
        }
        addSaleCost(details, document, thirdParty);

        addWithholdings(details, document, activeTaxes, thirdParty);
        BigDecimal netCounterpart = document.totals().total().value();
        boolean debitCounterpart = document.type() == DocumentType.SALE_INVOICE
                || document.type() == DocumentType.PURCHASE_RETURN;
        String counterpartAccount = document.type().isReturn()
                ? (debitCounterpart ? RECEIVABLE_ACCOUNT : PAYABLE_ACCOUNT)
                : paymentAccount(document);
        add(details, counterpartAccount, thirdParty, null,
                "Contrapartida documento " + document.number().display(),
                debitCounterpart ? netCounterpart : BigDecimal.ZERO,
                debitCounterpart ? BigDecimal.ZERO : netCounterpart);

        details = assignRequiredCostCenters(details, document.enterpriseId());
        AccountingNoteRequest request = new AccountingNoteRequest(document.type().prefix(),
                concept(document), document.issueDate(), document.enterpriseId(), ORIGIN,
                document.id().toString(), details);
        accountingNotes.createFromModule(request);
    }

    /** Usa el centro único de la empresa si la cuenta lo exige; con varios, no inventa una asignación. */
    private List<AccountingNoteDetailRequest> assignRequiredCostCenters(
            List<AccountingNoteDetailRequest> details, String enterpriseId) {
        List<co.unicauca.edu.co.contables.configuration.costCenters.domain.models.CostCenter> active = null;
        Map<String, AccountCatalogue> accountCache = new HashMap<>();
        List<AccountingNoteDetailRequest> result = new ArrayList<>(details.size());
        for (AccountingNoteDetailRequest detail : details) {
            String accountCode = canonicalAccountCode(detail.accountCode());
            AccountCatalogue account = accountCache.computeIfAbsent(accountCode,
                    code -> accounts.getAccountCatalogueByCode(code, enterpriseId));
            if (account == null || !Boolean.TRUE.equals(account.getCostCenter()) || detail.costCenterCode() != null) {
                result.add(withAccountCode(detail, accountCode));
                continue;
            }
            if (active == null) active = costCenters.findActiveLastLevelCostCenters(enterpriseId);
            if (active.size() != 1) {
                throw configurationError("La cuenta " + detail.accountCode()
                        + " exige centro de costo y la empresa debe tener exactamente uno activo para usarlo"
                        + " automáticamente en la integración de facturas");
            }
            result.add(new AccountingNoteDetailRequest(accountCode, detail.thirdPartyDocument(),
                    active.get(0).getCode(), detail.description(), detail.debit(), detail.credit()));
        }
        return result;
    }

    @Override
    public void onAnnulled(BillingDocument document) {
        requireStatus(document, DocumentStatus.ANULADA, "revertir");
        accountingNotes.reverseFromModule(ORIGIN, document.id().toString(), "billing-annulment",
                document.id().toString(), document.type().prefix(), document.issueDate(),
                "Reverso contable por anulación " + document.number().display(), document.enterpriseId());
    }

    private Long productCategoryId(long productId, BillingDocument document) {
        Product product = products.findById(productId, document.enterpriseId());
        return product == null ? null : product.getCategoryId();
    }

    /** Registra el segundo asiento de inventario/costo usando el costo efectivamente movido por Kardex. */
    private void addSaleCost(List<AccountingNoteDetailRequest> details, BillingDocument document, String thirdParty) {
        if (document.type() != DocumentType.SALE_INVOICE && document.type() != DocumentType.SALE_RETURN) return;
        Enterprise enterprise = enterpriseService.findById(java.util.UUID.fromString(document.enterpriseId()));
        if (enterprise == null || enterprise.getInventoryConfigurationType() == null) {
            throw configurationError("La empresa no tiene método de valoración de inventario configurado");
        }
        Map<Long, BigDecimal> quantities = new LinkedHashMap<>();
        for (DocumentLine line : document.lines()) {
            quantities.merge(line.productId(), line.quantity().value(), BigDecimal::add);
        }
        String kardexDocument = document.type() == DocumentType.SALE_RETURN
                ? document.original().number().display() : document.number().display();
        LocalDate kardexDate = document.type() == DocumentType.SALE_RETURN
                ? document.original().issueDate() : document.issueDate();
        for (Map.Entry<Long, BigDecimal> item : quantities.entrySet()) {
            Product product = products.findById(item.getKey(), document.enterpriseId());
            if (product == null || product.getProductTypeId() == null
                    || !productTypes.getProductTypeByIdAndEnterpriseId(
                            product.getProductTypeId(), document.enterpriseId()).isInventoryable()) {
                continue;
            }
            Long categoryId = productCategoryId(item.getKey(), document);
            if (categoryId == null) throw configurationError("El producto " + item.getKey() + " no tiene categoría contable");
            Category category = categories.findById(document.enterpriseId(), categoryId);
            if (category == null) throw configurationError("No se encontró categoría para el costo del producto " + item.getKey());
            BigDecimal cost = saleCostFromKardex(item.getKey(), kardexDocument, kardexDate,
                    enterprise.getInventoryConfigurationType(), item.getValue(), document.type().isReturn());
            String costAccount = accountCode(category.getCostId(), document.enterpriseId(), "cuenta de costo de ventas");
            String inventoryAccount = accountCode(category.getInventoryId(), document.enterpriseId(), "cuenta de inventario");
            boolean returnSale = document.type() == DocumentType.SALE_RETURN;
            add(details, returnSale ? inventoryAccount : costAccount, thirdParty, null,
                    returnSale ? "Reingreso de costo por devolución " : "Costo de venta Kardex ",
                    cost, BigDecimal.ZERO);
            add(details, returnSale ? costAccount : inventoryAccount, thirdParty, null,
                    returnSale ? "Reverso costo de venta por devolución " : "Salida de inventario Kardex ",
                    BigDecimal.ZERO, cost);
        }
    }

    private BigDecimal saleCostFromKardex(long productId, String invoiceNumber, LocalDate date,
            InventoryConfigurationTypeEnum method, BigDecimal returnedQuantity, boolean proportional) {
        if (method == InventoryConfigurationTypeEnum.PEPS) {
            var reports = pepsKardex.getRecordsKardexByProduct(productId, date, date, PageRequest.of(0, 500));
            var sale = reports.getContent().stream()
                    .filter(report -> Objects.equals(report.getDetail(), "Facturacion " + invoiceNumber))
                    .findFirst().orElse(null);
            if (sale != null && sale.getOutputTotalPrice().signum() > 0) {
                return proportional
                        ? prorate(sale.getOutputTotalPrice(), returnedQuantity,
                                BigDecimal.valueOf(sale.getOutputQuantity()))
                        : sale.getOutputTotalPrice();
            }
        } else {
            var records = weightedKardex.findProductId(productId, PageRequest.of(0, 500), date, date);
            var sale = records.getContent().stream()
                    .filter(record -> Objects.equals(record.getFactCode(), invoiceNumber))
                    .findFirst().orElse(null);
            if (sale != null && sale.getUnitPrice() != null && sale.getQuantity() > 0) {
                BigDecimal total = sale.getUnitPrice().multiply(BigDecimal.valueOf(sale.getQuantity()));
                return proportional
                        ? prorate(total, returnedQuantity, BigDecimal.valueOf(sale.getQuantity()))
                        : total;
            }
        }
        throw configurationError("Kardex no devolvió el costo de la factura " + invoiceNumber
                + " para el producto " + productId);
    }

    private static BigDecimal prorate(BigDecimal total, BigDecimal partialQuantity, BigDecimal originalQuantity) {
        if (originalQuantity.signum() <= 0 || partialQuantity.compareTo(originalQuantity) > 0) {
            throw configurationError("No se pudo determinar el costo proporcional de la devolución");
        }
        return total.multiply(partialQuantity).divide(originalQuantity, 2, RoundingMode.HALF_UP);
    }

    private Long categoryAccountId(DocumentType type, Category category) {
        return switch (type) {
            case SALE_INVOICE -> category.getSaleId();
            case PURCHASE_INVOICE -> category.getInventoryId();
            case SALE_RETURN -> category.getReturnId();
            case PURCHASE_RETURN -> category.getReturnPurchaseId() != null
                    ? category.getReturnPurchaseId() : category.getInventoryId();
        };
    }

    private void addTaxDetails(List<AccountingNoteDetailRequest> details, BillingDocument document,
            DocumentLine line, Category category, List<Tax> activeTaxes, String thirdParty) {
        if (line.taxAmount().value().signum() == 0) return;
        List<TaxComponent> components = line.taxes();
        if (components.isEmpty()) {
            throw configurationError("La línea " + line.lineNo()
                    + " tiene impuesto pero no conserva su desglose para resolver la cuenta contable");
        }
        BigDecimal allocated = BigDecimal.ZERO;
        for (int i = 0; i < components.size(); i++) {
            TaxComponent component = components.get(i);
            Tax tax = activeTaxes.stream()
                    .filter(candidate -> category.getTaxes() != null && category.getTaxes().contains(candidate.getId()))
                    .filter(candidate -> sameTax(candidate, component))
                    .findFirst()
                    .orElseThrow(() -> configurationError("No se encontró el impuesto " + component.name()
                            + " activo y asociado a la categoría del producto " + line.productCode()));
            BigDecimal amount = i == components.size() - 1
                    ? line.taxAmount().value().subtract(allocated)
                    : line.subtotal().value().multiply(component.rate()).divide(BigDecimal.valueOf(100), 2,
                            RoundingMode.HALF_UP);
            allocated = allocated.add(amount);
            String taxAccount = taxAccountCode(tax, document.type(), document.enterpriseId());
            boolean creditTax = document.type() == DocumentType.SALE_INVOICE
                    || document.type() == DocumentType.PURCHASE_RETURN;
            add(details, taxAccount, thirdParty, null, component.name() + " documento "
                    + document.number().display(), creditTax ? BigDecimal.ZERO : amount,
                    creditTax ? amount : BigDecimal.ZERO);
        }
    }

    private void addWithholdings(List<AccountingNoteDetailRequest> details, BillingDocument document,
            List<Tax> activeTaxes, String thirdParty) {
        if (document.withholdings() == null || document.withholdings().isEmpty()) return;
        for (Withholding withholding : document.withholdings()) {
            Tax tax = activeTaxes.stream().filter(candidate -> Objects.equals(candidate.getId(), withholding.taxId()))
                    .findFirst().orElseThrow(() -> configurationError("No se encontró la retención "
                            + withholding.taxName() + " activa para la empresa"));
            String code = taxAccountCode(tax, document.type(), document.enterpriseId());
            BigDecimal amount = withholding.amountOn(document.totals().subtotal()).value();
            boolean debit = document.type() == DocumentType.SALE_INVOICE;
            add(details, code, thirdParty, null, "Retención " + withholding.code() + " "
                    + document.number().display(), debit ? amount : BigDecimal.ZERO, debit ? BigDecimal.ZERO : amount);
        }
    }

    private String paymentAccount(BillingDocument document) {
        if (document.payment() != null && document.payment().paymentMethodId() != null) {
            PaymentMethod method = paymentMethods.findById(document.payment().paymentMethodId(), document.enterpriseId());
            if (method != null && method.getAccountingAccount() != null && !method.getAccountingAccount().isBlank()) {
                return method.getAccountingAccount().trim();
            }
        }
        return document.type() == DocumentType.SALE_INVOICE ? RECEIVABLE_ACCOUNT : PAYABLE_ACCOUNT;
    }

    private String taxAccountCode(Tax tax, DocumentType type, String enterpriseId) {
        var configured = type.kind() == co.unicauca.edu.co.contables.billing.domain.model.DocumentKind.SALE
                ? tax.getSalesTax() : tax.getPurchaseTax();
        if (configured == null || configured.getCode() == null || configured.getCode().isBlank()) {
            throw configurationError("El impuesto " + tax.getCode() + " no tiene cuenta contable configurada");
        }
        // Revalidar el código y aislamiento de empresa con el catálogo contable.
        return accountCodeByCode(configured.getCode(), enterpriseId, "cuenta del impuesto");
    }

    private String accountCode(Long id, String enterpriseId, String label) {
        if (id == null) throw configurationError("La categoría no tiene configurada su " + label);
        AccountCatalogue account = accounts.getAccountCatalogueById(id, enterpriseId);
        if (account == null || account.getCode() == null || !Objects.equals(account.getIdEnterprise(), enterpriseId)) {
            throw configurationError("No se encontró la " + label + " " + id + " para la empresa");
        }
        return canonicalAccountCode(account.getCode());
    }

    private String accountCodeByCode(String code, String enterpriseId, String label) {
        String canonicalCode = canonicalAccountCode(code);
        AccountCatalogue account = accounts.getAccountCatalogueByCode(canonicalCode, enterpriseId);
        if (account == null || account.getCode() == null) {
            throw configurationError("No se encontró la " + label + " " + canonicalCode + " para la empresa");
        }
        return canonicalAccountCode(account.getCode());
    }

    /**
     * Algunos catálogos exponen el texto "código - descripción". Los asientos y
     * las búsquedas del catálogo deben transportar exclusivamente el código.
     */
    private static String canonicalAccountCode(String value) {
        if (value == null) return null;
        String trimmed = value.trim();
        Matcher label = ACCOUNT_CODE_LABEL.matcher(trimmed);
        return label.matches() ? label.group(1) : trimmed;
    }

    private static AccountingNoteDetailRequest withAccountCode(
            AccountingNoteDetailRequest detail, String accountCode) {
        return new AccountingNoteDetailRequest(accountCode, detail.thirdPartyDocument(), detail.costCenterCode(),
                detail.description(), detail.debit(), detail.credit());
    }

    private static boolean sameTax(Tax tax, TaxComponent component) {
        return equalsIgnoreCase(tax.getCode(), component.name())
                || equalsIgnoreCase(tax.getDescription(), component.name());
    }

    private static boolean equalsIgnoreCase(String a, String b) {
        return a != null && b != null && a.trim().equalsIgnoreCase(b.trim());
    }

    private static void add(List<AccountingNoteDetailRequest> details, String account, String third,
            String costCenter, String description, BigDecimal debit, BigDecimal credit) {
        if (debit.signum() == 0 && credit.signum() == 0) return;
        details.add(new AccountingNoteDetailRequest(account, third, costCenter,
                description.length() > 255 ? description.substring(0, 255) : description, debit, credit));
    }

    private static String concept(BillingDocument document) {
        return switch (document.type()) {
            case SALE_INVOICE -> "Contabilización factura de venta ";
            case PURCHASE_INVOICE -> "Contabilización factura de compra ";
            case SALE_RETURN -> "Contabilización devolución en venta ";
            case PURCHASE_RETURN -> "Contabilización devolución en compra ";
        } + document.number().display();
    }

    private static void requireStatus(BillingDocument document, DocumentStatus expected, String action) {
        if (document.status() != expected) {
            throw new BillingException(BillingErrorCode.BILLING_INVALID_STATE,
                    "No se puede " + action + " un documento que no esté en estado " + expected);
        }
    }

    private static BillingException configurationError(String message) {
        return new BillingException(BillingErrorCode.BILLING_VALIDATION_ERROR, message);
    }
}
