package com.crosswalkdata.di.job.entries.secrets;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.Map;
import java.util.TreeMap;

/** AWS Signature Version 4 for a single request (enough for AWS JSON APIs such as Secrets Manager). */
final class AwsSigV4 {

  private AwsSigV4() {
  }

  /**
   * Returns the {@code Authorization} header value.
   *
   * @param headers every header that is sent and signed, including {@code host} and {@code x-amz-date}
   * @param amzDate {@code yyyyMMdd'T'HHmmss'Z'} in UTC, the same value as the {@code x-amz-date} header
   */
  static String authorization( String method, String path, String query, Map<String, String> headers, String body,
                               String accessKey, String secretKey, String region, String service, String amzDate ) {
    TreeMap<String, String> canonical = new TreeMap<>();
    headers.forEach( ( k, v ) -> canonical.put( k.toLowerCase(), v.trim().replaceAll( "\\s+", " " ) ) );
    StringBuilder canonicalHeaders = new StringBuilder();
    canonical.forEach( ( k, v ) -> canonicalHeaders.append( k ).append( ':' ).append( v ).append( '\n' ) );
    String signedHeaders = String.join( ";", canonical.keySet() );
    String canonicalRequest = method + "\n" + ( path == null || path.isEmpty() ? "/" : path ) + "\n"
      + ( query == null ? "" : query ) + "\n" + canonicalHeaders + "\n" + signedHeaders + "\n"
      + hex( sha256( body == null ? "" : body ) );
    String date = amzDate.substring( 0, 8 );
    String scope = date + "/" + region + "/" + service + "/aws4_request";
    String stringToSign = "AWS4-HMAC-SHA256\n" + amzDate + "\n" + scope + "\n" + hex( sha256( canonicalRequest ) );
    byte[] key = hmac( ( "AWS4" + secretKey ).getBytes( StandardCharsets.UTF_8 ), date );
    key = hmac( key, region );
    key = hmac( key, service );
    key = hmac( key, "aws4_request" );
    String signature = hex( hmac( key, stringToSign ) );
    return "AWS4-HMAC-SHA256 Credential=" + accessKey + "/" + scope + ", SignedHeaders=" + signedHeaders
      + ", Signature=" + signature;
  }

  private static byte[] sha256( String text ) {
    try {
      return MessageDigest.getInstance( "SHA-256" ).digest( text.getBytes( StandardCharsets.UTF_8 ) );
    } catch ( GeneralSecurityException e ) {
      throw new IllegalStateException( e );
    }
  }

  private static byte[] hmac( byte[] key, String data ) {
    try {
      Mac mac = Mac.getInstance( "HmacSHA256" );
      mac.init( new SecretKeySpec( key, "HmacSHA256" ) );
      return mac.doFinal( data.getBytes( StandardCharsets.UTF_8 ) );
    } catch ( GeneralSecurityException e ) {
      throw new IllegalStateException( e );
    }
  }

  static String hex( byte[] bytes ) {
    StringBuilder sb = new StringBuilder( bytes.length * 2 );
    for ( byte b : bytes ) {
      sb.append( Character.forDigit( ( b >> 4 ) & 0xF, 16 ) ).append( Character.forDigit( b & 0xF, 16 ) );
    }
    return sb.toString();
  }
}
