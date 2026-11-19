package co.unicauca.edu.co.contables.accounting.catalogue.accounting.manualnotes.application;

import co.unicauca.edu.co.contables.accounting.catalogue.accounting.manualnotes.dto.AccountingNoteRequest;
import java.time.LocalDate;

/** Puerto de entrada para crear una nota contable desde otro módulo del monolito. */
public interface AccountingNoteCreationPort {
    void createFromModule(AccountingNoteRequest request);

    void reverseFromModule(String sourceOriginModule, String sourceOriginId,
            String reversalOriginModule, String reversalOriginId, String documentTypeCode,
            LocalDate date, String concept, String enterpriseId);
}
