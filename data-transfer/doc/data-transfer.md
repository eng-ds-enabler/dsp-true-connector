# Data Transfer
## Consumer initiates transfer

**Assumption:** contract negotiation is successfully completed between consumer and provider and agreement is stored.

Consumer initiates flow by sending TransferRequestMessage to provider endpoint http://localhost:8090/transfers/request:

```
{
"@context":  "https://w3id.org/dspace/2024/1/context.json",
"@type": "TransferRequestMessage",
"consumerPid": "urn:uuid:CONSUMER_PID_TRANSFER",
"agreementId": "urn:uuid:AGREEMENT_ID",
"dct:format": "HttpData-PULL",
"callbackAddress": "https://consumer.callback.url"
}
```
After processing message, (validate if such agreement exists), provider will create TransferProcess response and send it to consumer.

```
{
"@context":  "https://w3id.org/dspace/2024/1/context.json",
"@type": "TransferProcess",
"consumerPid": "urn:uuid:CONSUMER_PID_TRANSFER",
"providerPid": "urn:uuid:PROVIDER_PID_TRANSFER",
"state": "REQUESTED"
}
```
In case that agreement with such id is not found, provider will send TransferError message

```
{
"@context":  "https://w3id.org/dspace/2024/1/context.json",
"@type": "TransferError",
"consumerPid": "urn:uuid:CONSUMER_PID_TRANSFER",
"providerPid": "urn:uuid:PROVIDER_PID_TRANSFER",
"code": "...",
"reason": [
{},
{}
]
}
```
Internally, provider will store callbackAddress and agreementId into TransferProcess document. Those 2 fields will be used to send TransferStartMessage, to generate download link and enforce agreement, once download link is accessed, like

```
"transfer_process" : [
{
"_id": "abc45798-4444-4932-8baf-ab7fd66ql4d5",
"_class": "it.eng.datatransfer.model.TransferProcess",
"providerPid": "urn:uuid:PROVIDER_PID_TRANSFER",
"consumerPid": "urn:uuid:CONSUMER_PID_TRANSFER",
"callbackAddress" : "http://localhost:8080/consumer/transfer/callback/",
"agreementId" : "urn:uuid:AGREEMENT_ID",
"state" : "REQUESTEDs",
"createdBy": "admin@mail.com",
"lastModifiedBy": "admin@mail.com",
"issued": "2024-04-23T16:26:00.000Z",
"modified": "2024-04-23T16:26:00.000Z",
"version": 0
}
]
```

Artifacts are always stored in S3 (RustFS or AWS S3), with the dataset ID as the object key. The DataAddress depends on the transfer format:
 - HTTP-PULL: the provider sends a presigned S3 GET URL for the artifact. An HTTP-PULL start is refused with 404 when the dataset has no artifact.
 - HTTP-PUSH: the consumer sends temporary S3 credentials for its own bucket, and the provider uploads the artifact there.

The provider does not serve artifact data through its own HTTP routes; there is no `/artifacts/{transactionId}` endpoint.

## Http-PULL

![http pull flow](diagrams/pull_data_transfer.png "http pull flow")

Connector will generate a presignedURL(download link), in following format:

```
http://localhost:9000/dsp-true-connector-provider-bucket/urn%3Auuid%3A71053997-02f8-4def-b445-a6b9ce5a1d18?response-content-disposition=attachment%3B%20filename%3D%22ENG-employee.json

```

### Consumer triggers download

Upon initiating, the data will be directly downloaded from S3 bucket, using presigned URL. The consumer will receive the data and store it in S3.


## Http-PUSH

![http push flow](diagrams/push_data_transfer.png "http push flow")

Connector acting as consumer will generate the DataAddress with S3 credentials that the connector acting as provider will use to upload the data in following format:

```
"dataAddress": {
    "endpointProperties": [
      {
        "name": "bucketName",
        "value": "dsp-true-connector-consumer"
      },
      {
        "name": "region",
        "value": "us-east-1"
      },
      {
        "name": "objectKey",
        "value": "urn:uuid:22644978-9b3d-4907-828f-7cb79d489996"
      },
      {
        "name": "accessKey",
        "value": "GetBucketUser-ece8f0de"
      },
      {
        "name": "secretKey",
        "value": "f0ca1d01-fd18-4168-b58a-81f6c1cf92dc"
      },
      {
        "name": "endpointOverride",
        "value": "http://localhost:9000"
      }
    ]
  }
```

### Provider triggers upload

Upon initiating, the data will be directly downloaded from S3 bucket, using presigned URL and then uploaded to the S3 bucket specified in the DataAddress.

## Async Tenant Context Propagation

In multi-tenant deployments, the active tenant is held in `TenantContextHolder`, a `ThreadLocal` set from the incoming request. HTTP-PULL and HTTP-PUSH transfers, and the automatic transfer retry loop, all hand off work to a Spring-managed executor or scheduler, which run on a separate worker thread. A plain `ThreadLocal` does not survive that hop — the worker thread would otherwise start with no tenant context.

To fix this, `it.eng.tools.configuration.TenantContextTaskDecorator` (a `org.springframework.core.task.TaskDecorator`) is installed on every executor/scheduler bean defined in `DataTransferConfiguration`:

- `httpPullTransferExecutor` — runs `HttpPullTransferStrategy` transfers
- `httpPushTransferExecutor` — runs `HttpPushTransferStrategy` transfers
- `transferTaskScheduler` — schedules the non-blocking retry delays used by `AutomaticDataTransferService` when a protocol message attempt fails and a retry is still within the configured retry budget

The decorator captures the submitting thread's tenant ID, sets it on the worker thread before the delegated task runs, and clears it in a `finally` block afterwards so pooled threads never leak tenant context into an unrelated task. This keeps tenant-scoped repository lookups, S3 bucket resolution (`TenantBucketResolver.resolveBucketName(tenantId)`), and audit logging correct for transfers and retries that execute off the original request thread. See [doc/architecture.md](../../doc/architecture.md) for the broader multi-tenant runtime picture.
