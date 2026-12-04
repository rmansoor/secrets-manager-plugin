package com.crosswalkdata.di.job.entries.secrets;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Clients for the supported secret stores. Each returns the secret as text: a JSON document for stores that hold
 * key/value secrets (Vault, usually AWS), or the plain value (Azure, plain AWS secrets).
 */
public final class SecretClients {

  static final ObjectMapper JSON = new ObjectMapper();
  private static final Duration TIMEOUT = Duration.ofSeconds( 30 );

  private SecretClients() {
  }

  /** A secret store. */
  public interface Store {
    /** The secret's text, or an IOException that never contains secret material. */
    String fetch( String reference ) throws IOException;
  }

  // ---------------------------------------------------------------- HashiCorp Vault (KV version 2)

  /** HashiCorp Vault KV v2. Logs in with AppRole when a role ID is given, otherwise uses the token. */
  public static final class Vault implements Store {
    private final HttpClient http = HttpClient.newBuilder().connectTimeout( TIMEOUT ).build();
    private final String address;
    private final String namespace;
    private final String mount;
    private final String roleId;
    private final String secretId;
    private String token;

    public Vault( String address, String namespace, String mount, String token, String roleId, String secretId ) {
      this.address = trimSlash( address );
      this.namespace = namespace;
      this.mount = blank( mount ) ? "secret" : mount.trim().replaceAll( "^/+|/+$", "" );
      this.token = token;
      this.roleId = roleId;
      this.secretId = secretId;
    }

    @Override
    public String fetch( String path ) throws IOException {
      if ( blank( token ) ) {
        login();
      }
      String clean = path.trim().replaceAll( "^/+", "" );
      HttpRequest request = base( address + "/v1/" + mount + "/data/" + clean ).header( "X-Vault-Token", token )
        .GET().build();
      JsonNode body = send( http, request, "Vault secret '" + clean + "'" );
      JsonNode data = body.path( "data" ).path( "data" );
      if ( data.isMissingNode() ) {
        throw new IOException( "Vault returned no data for '" + clean + "' (is it a KV version 2 secret?)" );
      }
      return data.toString();
    }

    private void login() throws IOException {
      if ( blank( roleId ) ) {
        throw new IOException( "Vault needs a token or an AppRole role ID" );
      }
      Map<String, String> creds = new LinkedHashMap<>();
      creds.put( "role_id", roleId );
      creds.put( "secret_id", secretId == null ? "" : secretId );
      HttpRequest request = base( address + "/v1/auth/approle/login" )
        .header( "Content-Type", "application/json" )
        .POST( HttpRequest.BodyPublishers.ofString( JSON.writeValueAsString( creds ) ) ).build();
      JsonNode body = send( http, request, "Vault AppRole login" );
      token = body.path( "auth" ).path( "client_token" ).asText( null );
      if ( blank( token ) ) {
        throw new IOException( "Vault AppRole login returned no client token" );
      }
    }

    private HttpRequest.Builder base( String url ) {
      HttpRequest.Builder b = HttpRequest.newBuilder( URI.create( url ) ).timeout( TIMEOUT )
        .header( "Accept", "application/json" );
      if ( !blank( namespace ) ) {
        b.header( "X-Vault-Namespace", namespace.trim() );
      }
      return b;
    }
  }

  // ---------------------------------------------------------------- AWS Secrets Manager

  /** AWS Secrets Manager GetSecretValue, signed with Signature V4. */
  public static final class Aws implements Store {
    private static final DateTimeFormatter AMZ_DATE = DateTimeFormatter.ofPattern( "yyyyMMdd'T'HHmmss'Z'" );
    private final HttpClient http = HttpClient.newBuilder().connectTimeout( TIMEOUT ).build();
    private final String region;
    private final String accessKey;
    private final String secretKey;
    private final String sessionToken;
    private final String endpoint;

    /**
     * @param endpoint blank for the regional AWS endpoint; set for VPC endpoints, LocalStack or tests
     */
    public Aws( String region, String accessKey, String secretKey, String sessionToken, String endpoint ) {
      this.region = blank( region ) ? env( "AWS_REGION", env( "AWS_DEFAULT_REGION", null ) ) : region.trim();
      this.accessKey = blank( accessKey ) ? env( "AWS_ACCESS_KEY_ID", null ) : accessKey.trim();
      this.secretKey = blank( secretKey ) ? env( "AWS_SECRET_ACCESS_KEY", null ) : secretKey;
      this.sessionToken = blank( accessKey ) && blank( sessionToken ) ? env( "AWS_SESSION_TOKEN", null )
        : sessionToken;
      this.endpoint = blank( endpoint ) ? "https://secretsmanager." + this.region + ".amazonaws.com"
        : trimSlash( endpoint );
    }

    @Override
    public String fetch( String secretId ) throws IOException {
      if ( blank( region ) || blank( accessKey ) || blank( secretKey ) ) {
        throw new IOException( "AWS Secrets Manager needs a region and credentials (on the entry, or in the "
          + "AWS_REGION, AWS_ACCESS_KEY_ID and AWS_SECRET_ACCESS_KEY environment variables)" );
      }
      Map<String, String> payload = new LinkedHashMap<>();
      payload.put( "SecretId", secretId.trim() );
      String body = JSON.writeValueAsString( payload );
      URI uri = URI.create( endpoint + "/" );
      String amzDate = ZonedDateTime.now( ZoneOffset.UTC ).format( AMZ_DATE );
      Map<String, String> signed = new LinkedHashMap<>();
      signed.put( "host", uri.getPort() > 0 ? uri.getHost() + ":" + uri.getPort() : uri.getHost() );
      signed.put( "x-amz-date", amzDate );
      signed.put( "x-amz-target", "secretsmanager.GetSecretValue" );
      signed.put( "content-type", "application/x-amz-json-1.1" );
      if ( !blank( sessionToken ) ) {
        signed.put( "x-amz-security-token", sessionToken );
      }
      String authorization = AwsSigV4.authorization( "POST", uri.getRawPath(), "", signed, body, accessKey,
        secretKey, region, "secretsmanager", amzDate );
      HttpRequest.Builder b = HttpRequest.newBuilder( uri ).timeout( TIMEOUT )
        .header( "Authorization", authorization )
        .POST( HttpRequest.BodyPublishers.ofString( body, StandardCharsets.UTF_8 ) );
      signed.forEach( ( k, v ) -> {
        if ( !"host".equals( k ) ) {
          b.header( k, v );
        }
      } );
      JsonNode result = send( http, b.build(), "AWS secret '" + secretId.trim() + "'" );
      JsonNode text = result.path( "SecretString" );
      if ( text.isMissingNode() || text.isNull() ) {
        throw new IOException( "AWS secret '" + secretId.trim() + "' has no SecretString (binary secrets are not "
          + "supported)" );
      }
      return text.asText();
    }
  }

  // ---------------------------------------------------------------- Azure Key Vault

  /** Azure Key Vault, signing in to Microsoft Entra ID with an application's client credentials. */
  public static final class Azure implements Store {
    private final HttpClient http = HttpClient.newBuilder().connectTimeout( TIMEOUT ).build();
    private final String vaultUrl;
    private final String tenantId;
    private final String clientId;
    private final String clientSecret;
    private final String authorityHost;
    private String token;

    /** @param authorityHost blank for https://login.microsoftonline.com (sovereign clouds and tests override it) */
    public Azure( String vaultUrl, String tenantId, String clientId, String clientSecret, String authorityHost ) {
      this.vaultUrl = trimSlash( vaultUrl );
      this.tenantId = tenantId;
      this.clientId = clientId;
      this.clientSecret = clientSecret;
      this.authorityHost = blank( authorityHost ) ? "https://login.microsoftonline.com" : trimSlash( authorityHost );
    }

    @Override
    public String fetch( String name ) throws IOException {
      if ( token == null ) {
        String form = "grant_type=client_credentials&client_id=" + enc( clientId ) + "&client_secret="
          + enc( clientSecret ) + "&scope=" + enc( "https://vault.azure.net/.default" );
        HttpRequest login = HttpRequest.newBuilder(
          URI.create( authorityHost + "/" + enc( tenantId ) + "/oauth2/v2.0/token" ) ).timeout( TIMEOUT )
          .header( "Content-Type", "application/x-www-form-urlencoded" )
          .POST( HttpRequest.BodyPublishers.ofString( form ) ).build();
        token = send( http, login, "Microsoft Entra ID sign-in" ).path( "access_token" ).asText( null );
        if ( blank( token ) ) {
          throw new IOException( "Microsoft Entra ID returned no access token" );
        }
      }
      String clean = name.trim();
      HttpRequest request = HttpRequest.newBuilder(
        URI.create( vaultUrl + "/secrets/" + enc( clean ) + "?api-version=7.4" ) ).timeout( TIMEOUT )
        .header( "Authorization", "Bearer " + token ).GET().build();
      JsonNode value = send( http, request, "Azure Key Vault secret '" + clean + "'" ).path( "value" );
      if ( value.isMissingNode() || value.isNull() ) {
        throw new IOException( "Azure Key Vault secret '" + clean + "' has no value" );
      }
      return value.asText();
    }
  }

  // ---------------------------------------------------------------- shared

  /** Extracts {@code key} (dot-separated for nested objects) from a JSON secret; blank returns the whole text. */
  public static String select( String secret, String key, String reference ) throws IOException {
    if ( blank( key ) ) {
      return secret;
    }
    JsonNode node;
    try {
      node = JSON.readTree( secret );
    } catch ( IOException e ) {
      throw new IOException( "Secret '" + reference + "' is not JSON, so key '" + key + "' cannot be selected" );
    }
    for ( String part : key.trim().split( "\\." ) ) {
      node = node.path( part );
    }
    if ( node.isMissingNode() || node.isNull() ) {
      throw new IOException( "Secret '" + reference + "' has no key '" + key + "'" );
    }
    return node.isValueNode() ? node.asText() : node.toString();
  }

  private static JsonNode send( HttpClient http, HttpRequest request, String what ) throws IOException {
    HttpResponse<String> response;
    try {
      response = http.send( request, HttpResponse.BodyHandlers.ofString( StandardCharsets.UTF_8 ) );
    } catch ( InterruptedException e ) {
      Thread.currentThread().interrupt();
      throw new IOException( "Interrupted while reading " + what, e );
    }
    int status = response.statusCode();
    if ( status < 200 || status >= 300 ) {
      // error bodies from these services describe the problem without echoing secret values
      throw new IOException( what + " failed with HTTP " + status + errorDetail( response.body() ) );
    }
    return JSON.readTree( response.body() );
  }

  private static String errorDetail( String body ) {
    if ( body == null || body.trim().isEmpty() ) {
      return "";
    }
    try {
      JsonNode n = JSON.readTree( body );
      String message = n.path( "errors" ).isArray() && n.path( "errors" ).size() > 0
        ? n.path( "errors" ).get( 0 ).asText()
        : n.path( "error" ).path( "message" ).asText( n.path( "message" ).asText( n.path( "error_description" )
          .asText( n.path( "error" ).asText( "" ) ) ) );
      return message.isEmpty() ? "" : ": " + ( message.length() > 200 ? message.substring( 0, 200 ) : message );
    } catch ( IOException e ) {
      return "";
    }
  }

  static boolean blank( String s ) {
    return s == null || s.trim().isEmpty();
  }

  private static String trimSlash( String url ) {
    String u = url == null ? "" : url.trim();
    return u.endsWith( "/" ) ? u.substring( 0, u.length() - 1 ) : u;
  }

  private static String enc( String s ) {
    return URLEncoder.encode( s == null ? "" : s, StandardCharsets.UTF_8 );
  }

  private static String env( String name, String fallback ) {
    String v = System.getenv( name );
    return blank( v ) ? fallback : v;
  }
}
