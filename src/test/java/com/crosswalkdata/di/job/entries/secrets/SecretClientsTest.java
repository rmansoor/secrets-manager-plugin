package com.crosswalkdata.di.job.entries.secrets;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class SecretClientsTest {

  private HttpServer server;
  private String base;
  private final AtomicInteger logins = new AtomicInteger();
  private final AtomicReference<String> lastAuth = new AtomicReference<>();
  private final AtomicReference<String> lastNamespace = new AtomicReference<>();

  @Before
  public void start() throws IOException {
    server = HttpServer.create( new InetSocketAddress( "127.0.0.1", 0 ), 0 );
    // Vault
    server.createContext( "/v1/auth/approle/login", ex -> {
      String body = read( ex );
      logins.incrementAndGet();
      if ( body.contains( "\"role_id\":\"etl-role\"" ) && body.contains( "\"secret_id\":\"etl-secret\"" ) ) {
        send( ex, 200, "{\"auth\":{\"client_token\":\"approle-token\"}}" );
      } else {
        send( ex, 400, "{\"errors\":[\"invalid role or secret ID\"]}" );
      }
    } );
    server.createContext( "/v1/kv/data/", ex -> {
      lastNamespace.set( ex.getRequestHeaders().getFirst( "X-Vault-Namespace" ) );
      String token = ex.getRequestHeaders().getFirst( "X-Vault-Token" );
      if ( !"root-token".equals( token ) && !"approle-token".equals( token ) ) {
        send( ex, 403, "{\"errors\":[\"permission denied\"]}" );
      } else if ( ex.getRequestURI().getPath().endsWith( "/etl/warehouse" ) ) {
        send( ex, 200, "{\"data\":{\"data\":{\"username\":\"etl\",\"password\":\"p@ss w0rd!\"},\"metadata\":{\"version\":3}}}" );
      } else {
        send( ex, 404, "{\"errors\":[]}" );
      }
    } );
    // Azure
    server.createContext( "/tenant-1/oauth2/v2.0/token", ex -> {
      String form = read( ex );
      logins.incrementAndGet();
      boolean ok = form.contains( "client_id=app-1" ) && form.contains( "client_secret=app-secret" )
        && form.contains( "scope=https%3A%2F%2Fvault.azure.net%2F.default" );
      send( ex, ok ? 200 : 401, ok ? "{\"access_token\":\"aad-token\",\"expires_in\":3599}"
        : "{\"error\":\"invalid_client\",\"error_description\":\"AADSTS7000215: Invalid client secret\"}" );
    } );
    server.createContext( "/secrets/", ex -> {
      if ( !"Bearer aad-token".equals( ex.getRequestHeaders().getFirst( "Authorization" ) ) ) {
        send( ex, 401, "{\"error\":{\"message\":\"unauthorized\"}}" );
        return;
      }
      boolean known = ex.getRequestURI().getPath().endsWith( "/secrets/sftp-password" )
        && "api-version=7.4".equals( ex.getRequestURI().getQuery() );
      send( ex, known ? 200 : 404, known ? "{\"value\":\"az-s3cr3t\",\"id\":\"x\"}"
        : "{\"error\":{\"message\":\"Secret not found\"}}" );
    } );
    // AWS
    server.createContext( "/", ex -> {
      lastAuth.set( ex.getRequestHeaders().getFirst( "Authorization" ) );
      String body = read( ex );
      boolean signed = lastAuth.get() != null && lastAuth.get().startsWith( "AWS4-HMAC-SHA256 Credential=AKIDTEST/" )
        && "secretsmanager.GetSecretValue".equals( ex.getRequestHeaders().getFirst( "X-Amz-Target" ) );
      if ( !signed ) {
        send( ex, 400, "{\"message\":\"missing signature\"}" );
      } else if ( body.contains( "\"SecretId\":\"prod/crm\"" ) ) {
        send( ex, 200, "{\"Name\":\"prod/crm\",\"SecretString\":\"{\\\"api\\\":{\\\"key\\\":\\\"aws-key-1\\\"}}\"}" );
      } else {
        send( ex, 400, "{\"__type\":\"ResourceNotFoundException\",\"message\":\"Secrets Manager can't find the specified secret.\"}" );
      }
    } );
    server.start();
    base = "http://127.0.0.1:" + server.getAddress().getPort();
  }

  @After
  public void stop() {
    server.stop( 0 );
  }

  @Test
  public void sigV4MatchesTheAwsTestSuite() {
    // AWS Signature Version 4 test suite, "get-vanilla"
    Map<String, String> headers = new LinkedHashMap<>();
    headers.put( "Host", "example.amazonaws.com" );
    headers.put( "X-Amz-Date", "20150830T123600Z" );
    String auth = AwsSigV4.authorization( "GET", "/", "", headers, "", "AKIDEXAMPLE",
      "wJalrXUtnFEMI/K7MDENG+bPxRfiCYEXAMPLEKEY", "us-east-1", "service", "20150830T123600Z" );
    assertEquals( "AWS4-HMAC-SHA256 Credential=AKIDEXAMPLE/20150830/us-east-1/service/aws4_request, "
      + "SignedHeaders=host;x-amz-date, "
      + "Signature=5fa00fa31553b73ebf1942676e86291e8372ff2a2260956d9b8aae1d763fbf31", auth );
  }

  @Test
  public void vaultWithTokenAndNamespace() throws Exception {
    SecretClients.Vault vault = new SecretClients.Vault( base + "/", "team-a", "kv", "root-token", null, null );
    String secret = vault.fetch( "etl/warehouse" );
    assertEquals( "p@ss w0rd!", SecretClients.select( secret, "password", "etl/warehouse" ) );
    assertEquals( "team-a", lastNamespace.get() );
  }

  @Test
  public void vaultAppRoleLogsInOnce() throws Exception {
    SecretClients.Vault vault = new SecretClients.Vault( base, null, "kv", null, "etl-role", "etl-secret" );
    vault.fetch( "etl/warehouse" );
    vault.fetch( "etl/warehouse" );
    assertEquals( 1, logins.get() );
  }

  @Test
  public void vaultErrorsAreReportedWithoutSecrets() {
    try {
      new SecretClients.Vault( base, null, "kv", "wrong", null, null ).fetch( "etl/warehouse" );
      fail();
    } catch ( IOException e ) {
      assertTrue( e.getMessage(), e.getMessage().contains( "HTTP 403" ) && e.getMessage().contains( "permission denied" ) );
      assertFalse( e.getMessage().contains( "wrong" ) );
    }
  }

  @Test
  public void azureKeyVault() throws Exception {
    SecretClients.Azure azure = new SecretClients.Azure( base, "tenant-1", "app-1", "app-secret", base );
    assertEquals( "az-s3cr3t", azure.fetch( "sftp-password" ) );
    try {
      azure.fetch( "missing" );
      fail();
    } catch ( IOException e ) {
      assertTrue( e.getMessage(), e.getMessage().contains( "HTTP 404" ) && e.getMessage().contains( "Secret not found" ) );
    }
    try {
      new SecretClients.Azure( base, "tenant-1", "app-1", "bad", base ).fetch( "sftp-password" );
      fail();
    } catch ( IOException e ) {
      assertTrue( e.getMessage(), e.getMessage().contains( "AADSTS7000215" ) );
      assertFalse( "the client secret must not be echoed", e.getMessage().contains( "bad" ) );
    }
  }

  @Test
  public void awsSecretsManagerWithNestedKey() throws Exception {
    SecretClients.Aws aws = new SecretClients.Aws( "eu-west-1", "AKIDTEST", "aws-secret", null, base );
    String secret = aws.fetch( "prod/crm" );
    assertEquals( "aws-key-1", SecretClients.select( secret, "api.key", "prod/crm" ) );
    assertTrue( lastAuth.get().contains( "/eu-west-1/secretsmanager/aws4_request" ) );
    try {
      aws.fetch( "prod/missing" );
      fail();
    } catch ( IOException e ) {
      assertTrue( e.getMessage(), e.getMessage().contains( "can't find the specified secret" ) );
    }
  }

  @Test
  public void selectReportsMissingKeysAndPlainSecrets() throws Exception {
    assertEquals( "plain", SecretClients.select( "plain", "", "x" ) );
    try {
      SecretClients.select( "{\"a\":1}", "b", "x" );
      fail();
    } catch ( IOException e ) {
      assertTrue( e.getMessage().contains( "no key 'b'" ) );
    }
    try {
      SecretClients.select( "not json", "a", "x" );
      fail();
    } catch ( IOException e ) {
      assertTrue( e.getMessage().contains( "not JSON" ) && !e.getMessage().contains( "not json" ) );
    }
  }

  private static String read( HttpExchange ex ) throws IOException {
    return new String( ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8 );
  }

  private static void send( HttpExchange ex, int status, String body ) throws IOException {
    byte[] b = body.getBytes( StandardCharsets.UTF_8 );
    ex.getResponseHeaders().add( "Content-Type", "application/json" );
    ex.sendResponseHeaders( status, b.length );
    try ( OutputStream out = ex.getResponseBody() ) {
      out.write( b );
    }
  }
}
