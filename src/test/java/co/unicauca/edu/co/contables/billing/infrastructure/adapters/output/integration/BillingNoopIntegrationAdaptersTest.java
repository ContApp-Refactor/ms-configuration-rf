package co.unicauca.edu.co.contables.billing.infrastructure.adapters.output.integration;

import static co.unicauca.edu.co.contables.billing.support.BillingTestData.emittedSale;
import static co.unicauca.edu.co.contables.billing.support.BillingTestData.readySaleDraft;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import co.unicauca.edu.co.contables.billing.application.ports.output.AccountingEntryPort;
import co.unicauca.edu.co.contables.billing.application.ports.output.StockMovementPort;
import co.unicauca.edu.co.contables.billing.domain.model.BillingDocument;
import co.unicauca.edu.co.contables.billing.domain.model.DocumentStatus;
import org.junit.jupiter.api.Test;

/** Verifica que el adaptador contable no acepte documentos en borrador. */
class BillingNoopIntegrationAdaptersTest {

    @Test
    void INT_1_the_noop_stock_adapter_implements_the_port_and_does_nothing() {
        StockMovementPort port = new BillingNoopStockMovementAdapter();
        BillingDocument emitted = emittedSale();

        assertThatCode(() -> {
            port.onEmitted(emitted);
            port.onAnnulled(emitted);
        }).doesNotThrowAnyException();
        assertThat(emitted.status()).isEqualTo(DocumentStatus.EMITIDA);
    }

    @Test
    void accounting_adapter_rejects_drafts_before_creating_a_note() {
        AccountingEntryPort port = new BillingNoopAccountingEntryAdapter(
                null, null, null, null, null, null, null, null, null, null, null);
        BillingDocument draft = readySaleDraft();

        assertThatThrownBy(() -> port.onEmitted(draft))
                .hasMessageContaining("estado EMITIDA");
        assertThatThrownBy(() -> port.onAnnulled(draft))
                .hasMessageContaining("estado ANULADA");
        assertThat(draft.status()).isEqualTo(DocumentStatus.BORRADOR);
    }
}
