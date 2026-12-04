package com.crosswalkdata.di.ui.job.entries.secrets;

import org.eclipse.swt.SWT;
import org.eclipse.swt.layout.FormAttachment;
import org.eclipse.swt.layout.FormData;
import org.eclipse.swt.widgets.Button;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Label;
import org.pentaho.di.core.Const;
import org.pentaho.di.ui.core.PropsUI;

/** Stacks "label | control" rows in a FormLayout, PDI style, so the dialogs stay readable. */
public final class FormRows {
  private final Composite parent;
  private final PropsUI props;
  private final int middle;
  private final int margin = Const.MARGIN;
  private Control last;

  public FormRows( Composite parent, PropsUI props, Control above ) {
    this.parent = parent;
    this.props = props;
    this.middle = props.getMiddlePct();
    this.last = above;
  }

  public Control last() {
    return last;
  }

  /** Adds a label on the left and lays out {@code control} on the right; {@code trailing} sits at the far right. */
  public <T extends Control> T row( String label, T control, Control trailing ) {
    Label wl = new Label( parent, SWT.RIGHT );
    wl.setText( label );
    props.setLook( wl );
    FormData fdl = new FormData();
    fdl.left = new FormAttachment( 0, 0 );
    fdl.right = new FormAttachment( middle, -margin );
    fdl.top = top( margin + 3 );
    wl.setLayoutData( fdl );

    props.setLook( control );
    FormData fd = new FormData();
    fd.left = new FormAttachment( middle, 0 );
    fd.top = top( margin );
    if ( trailing != null ) {
      props.setLook( trailing );
      FormData fdt = new FormData();
      fdt.right = new FormAttachment( 100, 0 );
      fdt.top = top( margin );
      trailing.setLayoutData( fdt );
      fd.right = new FormAttachment( trailing, -margin );
    } else {
      fd.right = new FormAttachment( 100, 0 );
    }
    control.setLayoutData( fd );
    last = control;
    return control;
  }

  public <T extends Control> T row( String label, T control ) {
    return row( label, control, null );
  }

  /** A checkbox in the control column, with its label to the left like every other setting. */
  public Button check( String label ) {
    return row( label, new Button( parent, SWT.CHECK ) );
  }

  private FormAttachment top( int offset ) {
    return last == null ? new FormAttachment( 0, offset ) : new FormAttachment( last, offset );
  }
}
