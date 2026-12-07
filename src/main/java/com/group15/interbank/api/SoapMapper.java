package com.group15.interbank.api;

import com.group15.interbank.api.generated.AccountInfo;
import com.group15.interbank.api.generated.AuditEntry;
import com.group15.interbank.api.generated.BankInfo;
import com.group15.interbank.api.generated.TransferInfo;
import com.group15.interbank.api.generated.TransferStatus;
import com.group15.interbank.service.view.Views.AccountView;
import com.group15.interbank.service.view.Views.AuditView;
import com.group15.interbank.service.view.Views.BankView;
import com.group15.interbank.service.view.Views.TransferView;

import javax.xml.datatype.DatatypeConfigurationException;
import javax.xml.datatype.DatatypeFactory;
import javax.xml.datatype.XMLGregorianCalendar;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.GregorianCalendar;

/** Converts service read models into the JAXB types generated from interbank.xsd. */
final class SoapMapper {

    private static final DatatypeFactory DATATYPES;

    static {
        try {
            DATATYPES = DatatypeFactory.newInstance();
        } catch (DatatypeConfigurationException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    private SoapMapper() {
    }

    static BankInfo toXml(BankView v) {
        BankInfo x = new BankInfo();
        x.setCode(v.code());
        x.setName(v.name());
        x.setCountry(v.country());
        return x;
    }

    static AccountInfo toXml(AccountView v) {
        AccountInfo x = new AccountInfo();
        x.setIban(v.iban());
        x.setOwnerName(v.ownerName());
        x.setBankCode(v.bankCode());
        x.setBankName(v.bankName());
        x.setBalance(v.balance());
        x.setCurrency(v.currency());
        x.setStatus(v.status());
        return x;
    }

    static TransferInfo toXml(TransferView v) {
        TransferInfo x = new TransferInfo();
        x.setTransactionId(v.transactionId().toString());
        x.setIdempotencyKey(v.idempotencyKey());
        x.setFromIban(v.fromIban());
        x.setFromBankCode(v.fromBankCode());
        x.setToIban(v.toIban());
        x.setToBankCode(v.toBankCode());
        x.setAmount(v.amount());
        x.setCurrency(v.currency());
        x.setDescription(v.description());
        x.setStatus(TransferStatus.fromValue(v.status().name()));
        x.setFailureReason(v.failureReason());
        x.setCreatedAt(toXml(v.createdAt()));
        x.setSettledAt(toXml(v.settledAt()));
        return x;
    }

    static AuditEntry toXml(AuditView v) {
        AuditEntry x = new AuditEntry();
        x.setTransactionId(v.transactionId().toString());
        x.setEventType(v.eventType());
        x.setTopic(v.topic());
        x.setPartition(v.partition());
        x.setOffset(v.offset());
        x.setPayload(v.payload());
        x.setRecordedAt(toXml(v.recordedAt()));
        return x;
    }

    static XMLGregorianCalendar toXml(Instant instant) {
        if (instant == null) {
            return null;
        }
        return DATATYPES.newXMLGregorianCalendar(GregorianCalendar.from(instant.atZone(ZoneOffset.UTC)));
    }
}
