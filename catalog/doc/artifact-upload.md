# Upload data

To upload and artifact(data) to the TRUE Connector you can use Postman and the following request:

![Artifact upload request](artifact-upload-request.png)

datasetID - id of the dataset for which you upload the artifact
file - the artifact file; it is stored in S3 with the dataset ID as the object key

**NOTE** Artifacts are always S3 files; datasets cannot reference data on an external URL. <br>
**NOTE** Content-type field should remain on auto!