# TCK Compliance

## DSP TRUEConnector configuration

Connector must be running using tck profile configuration.
This profile will use initial_data_tck.json file to load test data, that are mandatory for TCK tests.

Other important notice is that it will load services based on profile, which will rely on provided test data
(datasets, contract negotiations, agreements, etc.) to initiate next steps of TCK tests.

### S3 objects for seeded datasets

Every dataset artifact is an S3 file whose object key is the dataset ID, and the catalog only lists datasets
whose object exists in the tenant bucket. The seed files load metadata into MongoDB only, so each TCK
environment uploads the objects itself before the TCK runs:

- The startup mock-data upload (`InitialDataLoader`) stores `ENG-employee.json` under the key of the single
  catalog dataset `urn:uuid:fdc45798-a222-4955-8baf-ab7fd66ac4d5`.
- The 15 contract negotiation datasets `ACN0101`–`ACN0104`, `ACN0201`–`ACN0207` and `ACN0301`–`ACN0304`
  (tenant `engineering-a`, artifacts `urn:uuid:tck-artifact-<datasetId>`) get their objects from:
  - the in-repo run (`mvn -pl connector -Ptck verify`): `TCKCompliance` uploads them into the tenant's
    bucket (`dsp-true-connector-consumer`) before it starts the TCK runtime, deriving the IDs from the
    same mapping it passes to the TCK;
  - the `ci/tck` environment: the one-shot `s3-seed` service in `ci/tck/docker-compose.yml` creates the
    bucket `dsp-engineering` if needed and uploads `connector_tck_resources/ENG-employee.json` under the 15
    keys. The `tck_compliance.yml` workflow waits for `s3-seed` to exit with 0 before it starts the TCK.

When you add or rename a seeded dataset in `initial_data-tck.json`, update both upload lists, otherwise the
dataset is filtered out of the catalog and the TCK fails.

## TCK

### GitHub Action

This scenario tests the DSP TRUEConnector against TCK in a Dockerized environment using GitHub Action workflow.
The workflow builds the connector package and Docker image directly from the dispatched ref (rather than pulling the shared `:test` tag), logs in to `ghcr.io` with `packages: read`, seeds the TCK S3 objects, mints an `INTERNAL`-mode protocol JWT into a temporary TCK config file, and runs `eclipsedataspacetck/dsp-tck-runtime:latest`.

[GitHub Action workflow](https://github.com/eng-ds-enabler/dsp-true-connector/actions/workflows/tck_compliance.yml)

### CMD

Tested against TCK version v1.0.0-RC5

- Cloned TCK project
- Built following instructions on [TCK GitHub](https://github.com/eclipse-dataspacetck/dsp-tck/releases/tag/v1.0.0-RC5)
- Updated configuration file, which can be found [here](sample.tck.properties)
- Used console command:

```
 java -jar dsp/dsp-tck/build/libs/dsp-tck-runtime.jar -config config/tck/sample.tck.properties
```

#### Authentication

The protocol routes of the `INTERNAL` mode need `Authorization: Bearer <protocol token>`. The token is an
HS256 JWT signed with `application.security.jwt.secret` with claims `sub` `connector`,
`realm_access.roles` `["CONNECTOR"]`, `iat`, `exp` and `jti` (see
[security.md](../security.md#connector-to-connector-credentials-m2m)). `TCKCompliance` takes it from the
`ConnectorCredentialProvider` bean (`InternalProtocolTokenIssuer`) and sends `Bearer <minted token>`. For a
manual run, replace the `<protocol-token>` placeholder in [sample.tck.properties](sample.tck.properties)
with a minted token; it expires after `application.security.jwt.access-expiration-ms`.

Earlier runs sent a `Basic` header for the formerly seeded connector user. The `INTERNAL` protocol chain
does not accept Basic credentials, so that run failed 63 cases, all with 401. That header was the cause of
the baseline. The user is no longer seeded.

Console output of [tck run result](tck_compliancy_result.txt)

## Result

| Module                   | Description                                                                                         | Result      |
|--------------------------|-----------------------------------------------------------------------------------------------------|-------------|
| dsp-metadata             | Tests for the metadata endpoint in package org.eclipse.dataspacetck.dsp.verification.metadata       | 100% passed |
| dsp-catalog              | Tests for the catalog protocol in package org.eclipse.dataspacetck.dsp.verification.catalog         | 100% passed | 
| dsp-contract-negotiation | Tests for the contract negotiation protocol in package org.eclipse.dataspacetck.dsp.verification.cn | 100% passed |                                                              
| dsp-transfer-process     | Tests for the transfer process protocol in package org.eclipse.dataspacetck.dsp.verification.tp     | 100% passed |

```text
[2025-11-05T13:37:16.806510192] Passed tests: 65
[2025-11-05T13:37:16.806608045] Failed tests: 0

[2025-11-05T13:37:16.806710567] 🎉😃🚀All tests passed
```

Both the in-repo TCK run (`mvn -pl connector -Ptck verify`, against `dsp-tck` 1.0.0-RC5 with JUnit 5.13.4)
and the Dockerized `ci/tck` run (`eclipsedataspacetck/dsp-tck-runtime:latest` with a minted `INTERNAL`
protocol Bearer token) pass 65/65 cases with 0 failures.
