package com.crosswalkdata.di.job.entries.secrets;

import org.eclipse.swt.SWT;
import org.eclipse.swt.layout.FormAttachment;
import org.eclipse.swt.layout.FormData;
import org.eclipse.swt.program.Program;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Link;
import org.pentaho.di.ui.core.PropsUI;

import java.util.Optional;

/**
 * The license banner above a dialog's buttons (CWDI-164): "not licensed, preview 100 rows", "no plugin licensing in
 * this PDI" or "license ends on ...", with a link to the license portal's trial page when configured. Shown only when
 * there is something to say; a licensed dialog keeps its layout.
 */
public final class LicenseBanner {
  private LicenseBanner() {
  }

  /**
   * Adds the banner just above {@code buttons} and returns the control the dialog's content should end above: the
   * banner, or {@code buttons} itself when there is no banner.
   */
  public static Control above( Composite parent, Control buttons, int margin ) {
    Optional<String> text;
    try {
      text = PluginLicense.banner();
    } catch ( RuntimeException | LinkageError e ) {
      return buttons; // a banner must never stop the dialog from opening
    }
    if ( !text.isPresent() ) {
      return buttons;
    }
    Link link = new Link( parent, SWT.WRAP );
    PropsUI.getInstance().setLook( link );
    link.setText( text.get() );
    link.addListener( SWT.Selection, e -> {
      if ( e.text != null && !e.text.isEmpty() ) {
        Program.launch( e.text );
      }
    } );
    FormData fd = new FormData();
    fd.left = new FormAttachment( 0, 0 );
    fd.right = new FormAttachment( 100, 0 );
    fd.bottom = new FormAttachment( buttons, -margin * 2 );
    link.setLayoutData( fd );
    return link;
  }
}
