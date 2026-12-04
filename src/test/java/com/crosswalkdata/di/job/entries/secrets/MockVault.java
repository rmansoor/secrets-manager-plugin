package com.crosswalkdata.di.job.entries.secrets;

import com.sun.net.httpserver.HttpServer;

import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;

/** A minimal Vault KV v2 server for manual and Kitchen end-to-end checks: token "dev-token", secrets kv/etl/warehouse and kv/showcase. */
public final class MockVault {
  public static void main( String[] args ) throws Exception {
    HttpServer server = HttpServer.create( new InetSocketAddress( "127.0.0.1", Integer.parseInt( args[ 0 ] ) ), 0 );
    server.createContext( "/v1/kv/data/etl/warehouse", ex -> {
      boolean ok = "dev-token".equals( ex.getRequestHeaders().getFirst( "X-Vault-Token" ) );
      byte[] body = ( ok ? "{\"data\":{\"data\":{\"username\":\"etl_loader\",\"password\":\"Wh-Pa55!word\"}}}"
        : "{\"errors\":[\"permission denied\"]}" ).getBytes( StandardCharsets.UTF_8 );
      ex.sendResponseHeaders( ok ? 200 : 403, body.length );
      try ( OutputStream out = ex.getResponseBody() ) {
        out.write( body );
      }
    } );
    server.createContext( "/v1/kv/data/showcase", ex -> {
      boolean ok = "dev-token".equals( ex.getRequestHeaders().getFirst( "X-Vault-Token" ) );
      byte[] body = ( ok ? "{\"data\":{\"data\":{\"masking_key\":\"showcase-masking-key-2026\"}}}"
        : "{\"errors\":[\"permission denied\"]}" ).getBytes( StandardCharsets.UTF_8 );
      ex.sendResponseHeaders( ok ? 200 : 403, body.length );
      try ( OutputStream out = ex.getResponseBody() ) {
        out.write( body );
      }
    } );
    server.start();
    System.out.println( "Mock Vault on http://127.0.0.1:" + args[ 0 ] );
  }
}
