package com.crosswalkdata.di.job.entries.secrets;

import org.pentaho.di.cluster.SlaveServer;
import org.pentaho.di.core.CheckResultInterface;
import org.pentaho.di.core.Const;
import org.pentaho.di.core.Result;
import org.pentaho.di.core.annotations.JobEntry;
import org.pentaho.di.core.database.DatabaseMeta;
import org.pentaho.di.core.encryption.Encr;
import org.pentaho.di.core.exception.KettleException;
import org.pentaho.di.core.exception.KettleXMLException;
import org.pentaho.di.core.xml.XMLHandler;
import org.pentaho.di.i18n.BaseMessages;
import org.pentaho.di.job.Job;
import org.pentaho.di.job.JobMeta;
import org.pentaho.di.job.entry.JobEntryBase;
import org.pentaho.di.job.entry.JobEntryInterface;
import org.pentaho.di.repository.ObjectId;
import org.pentaho.di.repository.Repository;
import org.pentaho.metastore.api.IMetaStore;
import org.w3c.dom.Node;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * "Load Secrets" job entry: reads secrets from HashiCorp Vault, AWS Secrets Manager or Azure Key Vault and sets them
 * as variables for the rest of the job, so credentials never sit in transformations, jobs or kettle.properties.
 * Secret values are never logged.
 */
@JobEntry(
  id = "LoadSecrets",
  name = "LoadSecrets.Name",
  description = "LoadSecrets.Description",
  image = "com/crosswalkdata/di/job/entries/secrets/load-secrets.svg",
  categoryDescription = "i18n:org.pentaho.di.job:JobCategory.Category.General",
  i18nPackageName = "com.crosswalkdata.di.job.entries.secrets",
  documentationUrl = "LoadSecrets.DocumentationURL" )
public class JobEntryLoadSecrets extends JobEntryBase implements Cloneable, JobEntryInterface {

  private static final Class<?> PKG = JobEntryLoadSecrets.class;

  public enum Provider { VAULT, AWS, AZURE }

  public enum Scope { PARENT_JOB, ROOT_JOB }

  /** Plain settings, saved as-is. */
  static final String[] SETTINGS = { "provider", "scope", "vault_address", "vault_namespace", "vault_mount",
    "vault_role_id", "aws_region", "aws_access_key", "aws_endpoint", "azure_vault_url", "azure_tenant_id",
    "azure_client_id", "azure_authority_host" };
  /** Credentials, saved with PDI's password encoding unless they are variables. */
  static final String[] CREDENTIALS = { "vault_token", "vault_secret_id", "aws_secret_key", "aws_session_token",
    "azure_client_secret" };

  private Map<String, String> settings = new LinkedHashMap<>();
  private String[] variables = new String[ 0 ];
  private String[] references = new String[ 0 ];
  private String[] keys = new String[ 0 ];

  public JobEntryLoadSecrets( String name ) {
    super( name, "" );
    settings.put( "provider", Provider.VAULT.name() );
    settings.put( "scope", Scope.ROOT_JOB.name() );
    settings.put( "vault_mount", "secret" );
  }

  public JobEntryLoadSecrets() {
    this( "" );
  }

  public String get( String name ) {
    return settings.get( name );
  }

  public void set( String name, String value ) {
    settings.put( name, value );
  }

  public String[] getVariableNames() {
    return variables;
  }

  public String[] getReferences() {
    return references;
  }

  public String[] getKeys() {
    return keys;
  }

  public void setMappings( String[] variables, String[] references, String[] keys ) {
    this.variables = variables;
    this.references = references;
    this.keys = keys;
  }

  @Override
  public Object clone() {
    JobEntryLoadSecrets copy = (JobEntryLoadSecrets) super.clone();
    copy.settings = new LinkedHashMap<>( settings ); // super.clone() would otherwise share this map
    copy.variables = variables.clone();
    copy.references = references.clone();
    copy.keys = keys.clone();
    return copy;
  }

  private String value( String name ) {
    return environmentSubstitute( settings.get( name ) );
  }

  private String credential( String name ) {
    return Encr.decryptPasswordOptionallyEncrypted( environmentSubstitute( settings.get( name ) ) );
  }

  /** The configured store. */
  SecretClients.Store store() throws KettleException {
    Provider provider;
    try {
      provider = Provider.valueOf( Const.NVL( value( "provider" ), "VAULT" ).trim().toUpperCase() );
    } catch ( IllegalArgumentException e ) {
      throw new KettleException( BaseMessages.getString( PKG, "LoadSecrets.Error.Provider", get( "provider" ) ) );
    }
    switch ( provider ) {
      case AWS:
        return new SecretClients.Aws( value( "aws_region" ), value( "aws_access_key" ), credential( "aws_secret_key" ),
          credential( "aws_session_token" ), value( "aws_endpoint" ) );
      case AZURE:
        return new SecretClients.Azure( value( "azure_vault_url" ), value( "azure_tenant_id" ),
          value( "azure_client_id" ), credential( "azure_client_secret" ), value( "azure_authority_host" ) );
      default:
        if ( Const.isEmpty( value( "vault_address" ) ) ) {
          throw new KettleException( BaseMessages.getString( PKG, "LoadSecrets.Error.VaultAddress",
            Const.NVL( get( "vault_address" ), "" ) ) );
        }
        return new SecretClients.Vault( value( "vault_address" ), value( "vault_namespace" ), value( "vault_mount" ),
          credential( "vault_token" ), value( "vault_role_id" ), credential( "vault_secret_id" ) );
    }
  }

  @Override
  public Result execute( Result result, int nr ) {
    result.setResult( false );
    try {
      // License gate first: no request to a secret store happens before it allows the run.
      PluginLicense.require( getName() );
      PluginLicense.expiryNotice( getName() ).ifPresent( this::logBasic ); // renewal reminder; never blocks
      Scope scope = Scope.valueOf( Const.NVL( value( "scope" ), "ROOT_JOB" ).trim().toUpperCase() );
      SecretClients.Store store = store();
      Map<String, String> loaded = new LinkedHashMap<>();
      Map<String, String> cache = new LinkedHashMap<>(); // one call per secret, however many keys are read
      for ( int i = 0; i < variables.length; i++ ) {
        String variable = environmentSubstitute( variables[ i ] );
        String reference = environmentSubstitute( references[ i ] );
        if ( Const.isEmpty( variable ) || Const.isEmpty( reference ) ) {
          continue;
        }
        String secret = cache.get( reference );
        if ( secret == null ) {
          secret = store.fetch( reference );
          cache.put( reference, secret );
        }
        loaded.put( variable, SecretClients.select( secret, environmentSubstitute( i < keys.length ? keys[ i ] : "" ),
          reference ) );
      }
      apply( loaded, scope );
      logBasic( BaseMessages.getString( PKG, "LoadSecrets.Log.Loaded", loaded.size(), String.join( ", ",
        loaded.keySet() ) ) );
      result.setResult( true );
    } catch ( IOException | KettleException | IllegalArgumentException e ) {
      logError( BaseMessages.getString( PKG, "LoadSecrets.Error.Failed", e.getMessage() ) );
      result.setNrErrors( result.getNrErrors() + 1 );
    }
    return result;
  }

  /** Sets the variables on the parent job, and on every job above it for the root-job scope. */
  private void apply( Map<String, String> loaded, Scope scope ) {
    Job job = parentJob;
    while ( job != null ) {
      for ( Map.Entry<String, String> e : loaded.entrySet() ) {
        job.setVariable( e.getKey(), e.getValue() );
      }
      if ( scope == Scope.PARENT_JOB ) {
        break;
      }
      job = job.getParentJob();
    }
    for ( Map.Entry<String, String> e : loaded.entrySet() ) {
      setVariable( e.getKey(), e.getValue() );
    }
  }

  @Override
  public String getXML() {
    StringBuilder xml = new StringBuilder( super.getXML() );
    for ( String name : SETTINGS ) {
      xml.append( "      " ).append( XMLHandler.addTagValue( name, settings.get( name ) ) );
    }
    for ( String name : CREDENTIALS ) {
      xml.append( "      " ).append( XMLHandler.addTagValue( name,
        Encr.encryptPasswordIfNotUsingVariables( settings.get( name ) ) ) );
    }
    xml.append( "      <secrets>" ).append( Const.CR );
    for ( int i = 0; i < variables.length; i++ ) {
      xml.append( "        <secret>" ).append( XMLHandler.addTagValue( "variable", variables[ i ], false ) )
        .append( XMLHandler.addTagValue( "reference", references[ i ], false ) )
        .append( XMLHandler.addTagValue( "key", keys[ i ], false ) ).append( "</secret>" ).append( Const.CR );
    }
    xml.append( "      </secrets>" ).append( Const.CR );
    return xml.toString();
  }

  @Override
  public void loadXML( Node entrynode, List<DatabaseMeta> databases, List<SlaveServer> slaveServers,
                       Repository rep, IMetaStore metaStore ) throws KettleXMLException {
    try {
      super.loadXML( entrynode, databases, slaveServers );
      for ( String name : SETTINGS ) {
        settings.put( name, XMLHandler.getTagValue( entrynode, name ) );
      }
      for ( String name : CREDENTIALS ) {
        settings.put( name, Encr.decryptPasswordOptionallyEncrypted( XMLHandler.getTagValue( entrynode, name ) ) );
      }
      Node secrets = XMLHandler.getSubNode( entrynode, "secrets" );
      int n = XMLHandler.countNodes( secrets, "secret" );
      variables = new String[ n ];
      references = new String[ n ];
      keys = new String[ n ];
      for ( int i = 0; i < n; i++ ) {
        Node s = XMLHandler.getSubNodeByNr( secrets, "secret", i );
        variables[ i ] = XMLHandler.getTagValue( s, "variable" );
        references[ i ] = XMLHandler.getTagValue( s, "reference" );
        keys[ i ] = XMLHandler.getTagValue( s, "key" );
      }
    } catch ( Exception e ) {
      throw new KettleXMLException( "Unable to load the Load Secrets job entry from XML", e );
    }
  }

  @Override
  public void saveRep( Repository rep, IMetaStore metaStore, ObjectId jobId ) throws KettleException {
    for ( String name : SETTINGS ) {
      rep.saveJobEntryAttribute( jobId, getObjectId(), name, settings.get( name ) );
    }
    for ( String name : CREDENTIALS ) {
      rep.saveJobEntryAttribute( jobId, getObjectId(), name, Encr.encryptPasswordIfNotUsingVariables( settings.get( name ) ) );
    }
    for ( int i = 0; i < variables.length; i++ ) {
      rep.saveJobEntryAttribute( jobId, getObjectId(), i, "secret_variable", variables[ i ] );
      rep.saveJobEntryAttribute( jobId, getObjectId(), i, "secret_reference", references[ i ] );
      rep.saveJobEntryAttribute( jobId, getObjectId(), i, "secret_key", keys[ i ] );
    }
  }

  @Override
  public void loadRep( Repository rep, IMetaStore metaStore, ObjectId entryId, List<DatabaseMeta> databases,
                       List<SlaveServer> slaveServers ) throws KettleException {
    for ( String name : SETTINGS ) {
      settings.put( name, rep.getJobEntryAttributeString( entryId, name ) );
    }
    for ( String name : CREDENTIALS ) {
      settings.put( name, Encr.decryptPasswordOptionallyEncrypted( rep.getJobEntryAttributeString( entryId, name ) ) );
    }
    int n = rep.countNrJobEntryAttributes( entryId, "secret_variable" );
    variables = new String[ n ];
    references = new String[ n ];
    keys = new String[ n ];
    for ( int i = 0; i < n; i++ ) {
      variables[ i ] = rep.getJobEntryAttributeString( entryId, i, "secret_variable" );
      references[ i ] = rep.getJobEntryAttributeString( entryId, i, "secret_reference" );
      keys[ i ] = rep.getJobEntryAttributeString( entryId, i, "secret_key" );
    }
  }

  @Override
  public boolean evaluates() {
    return true;
  }

  @Override
  public boolean isUnconditional() {
    return false;
  }

  @Override
  public String getDialogClassName() {
    return "com.crosswalkdata.di.ui.job.entries.secrets.JobEntryLoadSecretsDialog";
  }

  @Override
  public void check( List<CheckResultInterface> remarks, JobMeta jobMeta, org.pentaho.di.core.variables.VariableSpace space,
                     Repository repository, IMetaStore metaStore ) {
    List<String> problems = new ArrayList<>();
    if ( variables.length == 0 ) {
      problems.add( BaseMessages.getString( PKG, "LoadSecrets.Check.NoSecrets" ) );
    }
    for ( String problem : problems ) {
      remarks.add( new org.pentaho.di.core.CheckResult( CheckResultInterface.TYPE_RESULT_ERROR, problem, this ) );
    }
  }
}
