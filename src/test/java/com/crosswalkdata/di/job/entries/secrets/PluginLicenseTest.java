package com.crosswalkdata.di.job.entries.secrets;

import org.junit.After;
import org.junit.BeforeClass;
import org.junit.Test;
import org.pentaho.di.core.KettleClientEnvironment;
import org.pentaho.di.core.Result;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

public class PluginLicenseTest {

  @BeforeClass
  public static void initKettle() throws Exception {
    KettleClientEnvironment.init();
  }

  @After
  public void restore() {
    PluginLicenseTestSupport.reset();
  }

  @Test
  public void deniedEntryFailsBeforeContactingTheStore() {
    PluginLicenseTestSupport.deny( "ENTITLEMENT_MISSING" );
    JobEntryLoadSecrets entry = new JobEntryLoadSecrets( "Load secrets" );
    // an unreachable address: a request would fail differently, so a clean denial proves nothing was contacted
    entry.set( "vault_address", "http://127.0.0.1:9" );
    entry.set( "vault_token", "t" );
    entry.setMappings( new String[] { "X" }, new String[] { "a/b" }, new String[] { "" } );
    Result result = entry.execute( new Result(), 0 );
    assertFalse( result.getResult() );
    assertEquals( 1, result.getNrErrors() );
  }

  @Test
  public void pdiWithoutTheRuntimeIsRefused() {
    PluginLicenseTestSupport.missingRuntime();
    JobEntryLoadSecrets entry = new JobEntryLoadSecrets( "Load secrets" );
    entry.setMappings( new String[] { "X" }, new String[] { "a/b" }, new String[] { "" } );
    assertFalse( entry.execute( new Result(), 0 ).getResult() );
  }
}
