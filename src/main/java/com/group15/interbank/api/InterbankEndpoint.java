package com.group15.interbank.api;

import com.group15.interbank.api.generated.GetAccountRequest;
import com.group15.interbank.api.generated.GetAccountResponse;
import com.group15.interbank.api.generated.GetAuditLogRequest;
import com.group15.interbank.api.generated.GetAuditLogResponse;
import com.group15.interbank.api.generated.InitiateTransferRequest;
import com.group15.interbank.api.generated.InitiateTransferResponse;
import com.group15.interbank.api.generated.ListAccountsRequest;
import com.group15.interbank.api.generated.ListAccountsResponse;
import com.group15.interbank.api.generated.ListBanksRequest;
import com.group15.interbank.api.generated.ListBanksResponse;
import com.group15.interbank.api.generated.ListTransactionsRequest;
import com.group15.interbank.api.generated.ListTransactionsResponse;
import com.group15.interbank.api.generated.VerifyTransactionRequest;
import com.group15.interbank.api.generated.VerifyTransactionResponse;
import com.group15.interbank.domain.TransferStatus;
import com.group15.interbank.service.InitiateTransferCommand;
import com.group15.interbank.service.QueryService;
import com.group15.interbank.service.TransferService;
import com.group15.interbank.service.view.Views.InitiateResult;
import com.group15.interbank.service.view.Views.Verification;
import org.springframework.ws.server.endpoint.annotation.Endpoint;
import org.springframework.ws.server.endpoint.annotation.PayloadRoot;
import org.springframework.ws.server.endpoint.annotation.RequestPayload;
import org.springframework.ws.server.endpoint.annotation.ResponsePayload;

import java.util.UUID;

import static com.group15.interbank.api.WebServiceConfig.NAMESPACE;

/** SOAP operations of the Interbank Payment Service (see /ws/interbank.wsdl). */
@Endpoint
public class InterbankEndpoint {

    private final TransferService transferService;
    private final QueryService queryService;

    public InterbankEndpoint(TransferService transferService, QueryService queryService) {
        this.transferService = transferService;
        this.queryService = queryService;
    }

    @PayloadRoot(namespace = NAMESPACE, localPart = "InitiateTransferRequest")
    @ResponsePayload
    public InitiateTransferResponse initiateTransfer(@RequestPayload InitiateTransferRequest request) {
        InitiateResult result = transferService.initiate(new InitiateTransferCommand(
                request.getIdempotencyKey(),
                request.getFromIban(),
                request.getToIban(),
                request.getToBankCode(),
                request.getAmount(),
                request.getCurrency(),
                blankToNull(request.getDescription())));

        InitiateTransferResponse response = new InitiateTransferResponse();
        response.setTransfer(SoapMapper.toXml(result.transfer()));
        response.setMessage(result.replayed()
                ? "Duplicate request: returning the existing transfer (no money moved)"
                : "Transfer accepted and sent to the receiving bank for settlement");
        return response;
    }

    @PayloadRoot(namespace = NAMESPACE, localPart = "VerifyTransactionRequest")
    @ResponsePayload
    public VerifyTransactionResponse verifyTransaction(@RequestPayload VerifyTransactionRequest request) {
        Verification v = queryService.verify(UUID.fromString(request.getTransactionId()));

        VerifyTransactionResponse response = new VerifyTransactionResponse();
        response.setTransfer(SoapMapper.toXml(v.transfer()));
        response.setVerified(v.verified());
        response.setVerificationMessage(v.message());
        v.events().forEach(e -> response.getEvent().add(SoapMapper.toXml(e)));
        return response;
    }

    @PayloadRoot(namespace = NAMESPACE, localPart = "GetAccountRequest")
    @ResponsePayload
    public GetAccountResponse getAccount(@RequestPayload GetAccountRequest request) {
        GetAccountResponse response = new GetAccountResponse();
        response.setAccount(SoapMapper.toXml(queryService.getAccount(request.getIban())));
        return response;
    }

    @PayloadRoot(namespace = NAMESPACE, localPart = "ListBanksRequest")
    @ResponsePayload
    public ListBanksResponse listBanks(@RequestPayload ListBanksRequest request) {
        ListBanksResponse response = new ListBanksResponse();
        queryService.listBanks().forEach(b -> response.getBank().add(SoapMapper.toXml(b)));
        return response;
    }

    @PayloadRoot(namespace = NAMESPACE, localPart = "ListAccountsRequest")
    @ResponsePayload
    public ListAccountsResponse listAccounts(@RequestPayload ListAccountsRequest request) {
        ListAccountsResponse response = new ListAccountsResponse();
        queryService.listAccounts(request.getBankCode())
                .forEach(a -> response.getAccount().add(SoapMapper.toXml(a)));
        return response;
    }

    @PayloadRoot(namespace = NAMESPACE, localPart = "ListTransactionsRequest")
    @ResponsePayload
    public ListTransactionsResponse listTransactions(@RequestPayload ListTransactionsRequest request) {
        TransferStatus status = request.getStatus() == null ? null : TransferStatus.valueOf(request.getStatus().value());
        ListTransactionsResponse response = new ListTransactionsResponse();
        queryService.listTransfers(request.getIban(), status, request.getLimit())
                .forEach(t -> response.getTransfer().add(SoapMapper.toXml(t)));
        return response;
    }

    @PayloadRoot(namespace = NAMESPACE, localPart = "GetAuditLogRequest")
    @ResponsePayload
    public GetAuditLogResponse getAuditLog(@RequestPayload GetAuditLogRequest request) {
        GetAuditLogResponse response = new GetAuditLogResponse();
        queryService.latestAuditEvents(request.getLimit())
                .forEach(e -> response.getEvent().add(SoapMapper.toXml(e)));
        return response;
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }
}
