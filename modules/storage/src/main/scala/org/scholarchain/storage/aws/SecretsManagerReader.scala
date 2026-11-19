package org.scholarchain.storage.aws

import scala.util.control.NonFatal

import software.amazon.awssdk.awscore.exception.AwsServiceException
import software.amazon.awssdk.core.exception.SdkClientException
import software.amazon.awssdk.services.secretsmanager.SecretsManagerClient
import software.amazon.awssdk.services.secretsmanager.model.{
  DecryptionFailureException,
  GetSecretValueRequest,
  ResourceNotFoundException
}

import org.scholarchain.storage.api.{Redacted, SecretError, SecretReader}

/** `SecretReader` over AWS Secrets Manager (`software.amazon.awssdk:secretsmanager`, synchronous
  * client), P13B-B4.
  *
  * SDK operation: `GetSecretValue` of the `AWSCURRENT` version (no version stage or ID is sent).
  * Only `SecretString` is read; a secret stored as `SecretBinary` only is `Failed("BinarySecret")`
  * and is never decoded. The value goes straight into `Redacted`.
  *
  * Hygiene: the response object (whose SDK `toString` already hides the value) is never printed,
  * logged or kept. Errors carry only the service error code, never the service message (which can
  * echo the ARN) and never the ID: `ResourceNotFoundException` is `NotFound`; `AccessDenied*` and
  * `DecryptionFailure` are `AccessDenied`; throttling is `Throttled`; a 5xx or a client failure is
  * `Failed(retryable = true)`; other 4xx (`InvalidParameter`, `InvalidRequest`) are
  * `Failed(retryable = false)`.
  */
final class SecretsManagerReader(client: SecretsManagerClient) extends SecretReader {

  def read(secretId: String): Either[SecretError, Redacted] =
    if (secretId == null || secretId.isEmpty) Left(SecretError.Failed("InvalidParameter", false))
    else
      try {
        val r = client.getSecretValue(GetSecretValueRequest.builder().secretId(secretId).build())
        val text = r.secretString()
        if (text == null)
          Left(
            SecretError
              .Failed(if (r.secretBinary() != null) "BinarySecret" else "NoSecretString", false)
          )
        else Redacted.of(text).toRight(SecretError.Failed("EmptySecretString", false))
      } catch {
        case _: ResourceNotFoundException  => Left(SecretError.NotFound)
        case e: DecryptionFailureException => Left(SecretError.AccessDenied(AwsErrors.code(e)))
        case e: AwsServiceException        =>
          val code = AwsErrors.code(e)
          if (e.statusCode() == 429 || e.isThrottlingException || code.contains("Throttl"))
            Left(SecretError.Throttled(code))
          else if (code.startsWith("AccessDenied") || e.statusCode() == 403)
            Left(SecretError.AccessDenied(code))
          else if (e.statusCode() >= 500) Left(SecretError.Failed(code, retryable = true))
          else if (AwsErrors.notFound(e)) Left(SecretError.NotFound)
          else Left(SecretError.Failed(code, retryable = false))
        case e: SdkClientException =>
          Left(SecretError.Failed(e.getClass.getSimpleName, retryable = true))
        case NonFatal(e) => Left(SecretError.Failed(e.getClass.getSimpleName, retryable = false))
      }
}
