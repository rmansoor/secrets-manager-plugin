package com.crosswalkdata.di.ui.job.entries.secrets;

import com.crosswalkdata.di.job.entries.secrets.JobEntryLoadSecrets;
import org.eclipse.swt.SWT;
import org.eclipse.swt.custom.CCombo;
import org.eclipse.swt.events.ShellAdapter;
import org.eclipse.swt.events.ShellEvent;
import org.eclipse.swt.layout.FormAttachment;
import org.eclipse.swt.layout.FormData;
import org.eclipse.swt.layout.FormLayout;
import org.eclipse.swt.widgets.Button;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Label;
import org.eclipse.swt.widgets.Shell;
import org.eclipse.swt.widgets.TableItem;
import org.eclipse.swt.widgets.Text;
import org.pentaho.di.core.Const;
import org.pentaho.di.i18n.BaseMessages;
import org.pentaho.di.job.JobMeta;
import org.pentaho.di.job.entry.JobEntryDialogInterface;
import org.pentaho.di.job.entry.JobEntryInterface;
import org.pentaho.di.repository.Repository;
import org.pentaho.di.ui.core.widget.ColumnInfo;
import org.pentaho.di.ui.core.widget.PasswordTextVar;
import org.pentaho.di.ui.core.widget.TableView;
import org.pentaho.di.ui.core.widget.TextVar;
import org.pentaho.di.ui.job.dialog.JobDialog;
import org.pentaho.di.ui.job.entry.JobEntryDialog;
import org.pentaho.di.ui.trans.step.BaseStepDialog;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Settings dialog of the "Load Secrets" job entry. */
public class JobEntryLoadSecretsDialog extends JobEntryDialog implements JobEntryDialogInterface {

  private static final Class<?> PKG = JobEntryLoadSecrets.class;

  private final JobEntryLoadSecrets entry;
  private boolean changed;
  private Text wName;
  private CCombo wProvider;
  private CCombo wScope;
  private final Map<String, Control> fields = new LinkedHashMap<>();
  private TableView wSecrets;

  public JobEntryLoadSecretsDialog( Shell parent, JobEntryInterface entry, Repository rep, JobMeta jobMeta ) {
    super( parent, entry, rep, jobMeta );
    this.entry = (JobEntryLoadSecrets) entry;
    if ( this.entry.getName() == null ) {
      this.entry.setName( BaseMessages.getString( PKG, "LoadSecrets.Name" ) );
    }
  }

  private static String msg( String key ) {
    return BaseMessages.getString( PKG, key );
  }

  @Override
  public JobEntryInterface open() {
    Shell parent = getParent();
    Display display = parent.getDisplay();
    shell = new Shell( parent, props.getJobsDialogStyle() );
    props.setLook( shell );
    JobDialog.setShellImage( shell, entry );
    changed = entry.hasChanged();
    FormLayout layout = new FormLayout();
    layout.marginWidth = Const.FORM_MARGIN;
    layout.marginHeight = Const.FORM_MARGIN;
    shell.setLayout( layout );
    shell.setText( msg( "LoadSecretsDialog.Shell.Title" ) );
    int margin = Const.MARGIN;

    FormRows rows = new FormRows( shell, props, null );
    wName = rows.row( msg( "LoadSecretsDialog.Name.Label" ), new Text( shell, SWT.SINGLE | SWT.LEFT | SWT.BORDER ) );
    wProvider = rows.row( msg( "LoadSecretsDialog.Provider.Label" ), new CCombo( shell, SWT.BORDER | SWT.READ_ONLY ) );
    wProvider.setItems( new String[] { "VAULT", "AWS", "AZURE" } );
    wScope = rows.row( msg( "LoadSecretsDialog.Scope.Label" ), new CCombo( shell, SWT.BORDER | SWT.READ_ONLY ) );
    wScope.setItems( new String[] { "ROOT_JOB", "PARENT_JOB" } );
    wScope.setToolTipText( msg( "LoadSecretsDialog.Scope.Help" ) );
    text( rows, "vault_address", "LoadSecretsDialog.VaultAddress.Label", false );
    text( rows, "vault_namespace", "LoadSecretsDialog.VaultNamespace.Label", false );
    text( rows, "vault_mount", "LoadSecretsDialog.VaultMount.Label", false );
    text( rows, "vault_token", "LoadSecretsDialog.VaultToken.Label", true );
    text( rows, "vault_role_id", "LoadSecretsDialog.VaultRoleId.Label", false );
    text( rows, "vault_secret_id", "LoadSecretsDialog.VaultSecretId.Label", true );
    text( rows, "aws_region", "LoadSecretsDialog.AwsRegion.Label", false );
    text( rows, "aws_access_key", "LoadSecretsDialog.AwsAccessKey.Label", false );
    text( rows, "aws_secret_key", "LoadSecretsDialog.AwsSecretKey.Label", true );
    text( rows, "aws_session_token", "LoadSecretsDialog.AwsSessionToken.Label", true );
    text( rows, "aws_endpoint", "LoadSecretsDialog.AwsEndpoint.Label", false );
    text( rows, "azure_vault_url", "LoadSecretsDialog.AzureVaultUrl.Label", false );
    text( rows, "azure_tenant_id", "LoadSecretsDialog.AzureTenant.Label", false );
    text( rows, "azure_client_id", "LoadSecretsDialog.AzureClientId.Label", false );
    text( rows, "azure_client_secret", "LoadSecretsDialog.AzureClientSecret.Label", true );
    text( rows, "azure_authority_host", "LoadSecretsDialog.AzureAuthority.Label", false );
    wProvider.addListener( SWT.Selection, e -> enable() );

    Button wOK = new Button( shell, SWT.PUSH );
    wOK.setText( msg( "System.Button.OK" ) );
    Button wCancel = new Button( shell, SWT.PUSH );
    wCancel.setText( msg( "System.Button.Cancel" ) );
    BaseStepDialog.positionBottomButtons( shell, new Button[] { wOK, wCancel }, margin, null );
    org.eclipse.swt.widgets.Control wLicense = com.crosswalkdata.di.job.entries.secrets.LicenseBanner.above( shell, wOK, margin );

    Label wl = new Label( shell, SWT.LEFT );
    wl.setText( msg( "LoadSecretsDialog.Secrets.Label" ) );
    props.setLook( wl );
    FormData fdl = new FormData();
    fdl.left = new FormAttachment( 0, 0 );
    fdl.top = new FormAttachment( rows.last(), margin * 2 );
    wl.setLayoutData( fdl );
    ColumnInfo[] columns = {
      new ColumnInfo( msg( "LoadSecretsDialog.Secrets.Variable" ), ColumnInfo.COLUMN_TYPE_TEXT, false ),
      new ColumnInfo( msg( "LoadSecretsDialog.Secrets.Reference" ), ColumnInfo.COLUMN_TYPE_TEXT, false ),
      new ColumnInfo( msg( "LoadSecretsDialog.Secrets.Key" ), ColumnInfo.COLUMN_TYPE_TEXT, false ) };
    for ( ColumnInfo c : columns ) {
      c.setUsingVariables( true );
    }
    wSecrets = new TableView( jobMeta, shell, SWT.BORDER | SWT.FULL_SELECTION | SWT.MULTI, columns,
      Math.max( 1, entry.getVariableNames().length ), null, props );
    FormData fd = new FormData();
    fd.left = new FormAttachment( 0, 0 );
    fd.right = new FormAttachment( 100, 0 );
    fd.top = new FormAttachment( wl, margin );
    fd.bottom = new FormAttachment( wLicense, -margin * 2 );
    wSecrets.setLayoutData( fd );

    wOK.addListener( SWT.Selection, e -> ok() );
    wCancel.addListener( SWT.Selection, e -> cancel() );
    shell.addShellListener( new ShellAdapter() {
      @Override
      public void shellClosed( ShellEvent e ) {
        cancel();
      }
    } );

    populate();
    BaseStepDialog.setSize( shell );
    shell.open();
    while ( !shell.isDisposed() ) {
      if ( !display.readAndDispatch() ) {
        display.sleep();
      }
    }
    return entry;
  }

  private void text( FormRows rows, String setting, String label, boolean secret ) {
    TextVar t = secret ? new PasswordTextVar( jobMeta, shell, SWT.SINGLE | SWT.LEFT | SWT.BORDER )
      : new TextVar( jobMeta, shell, SWT.SINGLE | SWT.LEFT | SWT.BORDER );
    rows.row( msg( label ), t );
    fields.put( setting, t );
  }

  private void enable() {
    String provider = wProvider.getText().toLowerCase();
    fields.forEach( ( k, c ) -> c.setEnabled( k.startsWith( provider ) ) );
  }

  private void populate() {
    wName.setText( Const.NVL( entry.getName(), "" ) );
    wName.selectAll();
    wProvider.setText( Const.NVL( entry.get( "provider" ), "VAULT" ) );
    wScope.setText( Const.NVL( entry.get( "scope" ), "ROOT_JOB" ) );
    fields.forEach( ( k, c ) -> ( (TextVar) c ).setText( Const.NVL( entry.get( k ), "" ) ) );
    wSecrets.removeAll();
    for ( int i = 0; i < entry.getVariableNames().length; i++ ) {
      wSecrets.add( Const.NVL( entry.getVariableNames()[ i ], "" ), Const.NVL( entry.getReferences()[ i ], "" ),
        Const.NVL( entry.getKeys()[ i ], "" ) );
    }
    wSecrets.removeEmptyRows();
    wSecrets.setRowNums();
    wSecrets.optWidth( true );
    enable();
  }

  private void ok() {
    if ( Const.isEmpty( wName.getText() ) ) {
      return;
    }
    entry.setName( wName.getText() );
    entry.set( "provider", wProvider.getText() );
    entry.set( "scope", wScope.getText() );
    fields.forEach( ( k, c ) -> entry.set( k, ( (TextVar) c ).getText() ) );
    List<String> v = new ArrayList<>();
    List<String> r = new ArrayList<>();
    List<String> k = new ArrayList<>();
    for ( int i = 0; i < wSecrets.nrNonEmpty(); i++ ) {
      TableItem item = wSecrets.getNonEmpty( i );
      v.add( item.getText( 1 ) );
      r.add( item.getText( 2 ) );
      k.add( item.getText( 3 ) );
    }
    entry.setMappings( v.toArray( new String[ 0 ] ), r.toArray( new String[ 0 ] ), k.toArray( new String[ 0 ] ) );
    entry.setChanged();
    dispose();
  }

  private void cancel() {
    entry.setChanged( changed );
    dispose();
  }

  private void dispose() {
    shell.dispose();
  }
}
