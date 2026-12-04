package com.crosswalkdata.di.job.entries.secrets;

import org.junit.BeforeClass;
import org.junit.Test;
import org.pentaho.di.core.KettleClientEnvironment;
import org.pentaho.di.core.xml.XMLHandler;
import org.w3c.dom.Node;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class JobEntryLoadSecretsTest {

  @BeforeClass
  public static void initKettle() throws Exception {
    KettleClientEnvironment.init();
  }

  @Test
  public void settingsSurviveXmlAndCredentialsAreNotPlainText() throws Exception {
    JobEntryLoadSecrets entry = new JobEntryLoadSecrets( "Load secrets" );
    entry.set( "provider", "AZURE" );
    entry.set( "azure_vault_url", "https://acme.vault.azure.net" );
    entry.set( "azure_client_secret", "client-secret-value" );
    entry.set( "vault_token", "${VAULT_TOKEN}" );
    entry.setMappings( new String[] { "DB_PASSWORD" }, new String[] { "warehouse-password" }, new String[] { "" } );

    String xml = entry.getXML();
    assertFalse( xml.contains( "client-secret-value" ) );
    assertTrue( "variables are kept as variables", xml.contains( "${VAULT_TOKEN}" ) );

    Node node = XMLHandler.getSubNode( XMLHandler.loadXMLString( "<entry>" + xml + "</entry>" ), "entry" );
    JobEntryLoadSecrets loaded = new JobEntryLoadSecrets();
    loaded.loadXML( node, null, null, null, null );
    assertEquals( "Load secrets", loaded.getName() );
    assertEquals( "AZURE", loaded.get( "provider" ) );
    assertEquals( "client-secret-value", loaded.get( "azure_client_secret" ) );
    assertArrayEquals( new String[] { "DB_PASSWORD" }, loaded.getVariableNames() );
    assertArrayEquals( new String[] { "warehouse-password" }, loaded.getReferences() );
  }

  @Test
  public void cloneIsIndependentOfTheOriginal() {
    JobEntryLoadSecrets entry = new JobEntryLoadSecrets( "e" );
    entry.set( "vault_address", "https://vault:8200" );
    JobEntryLoadSecrets copy = (JobEntryLoadSecrets) entry.clone();
    copy.set( "vault_address", "changed" );
    assertEquals( "https://vault:8200", entry.get( "vault_address" ) );
    assertEquals( "changed", copy.get( "vault_address" ) );
  }
}
