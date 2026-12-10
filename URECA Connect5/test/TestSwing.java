package test;

import java.awt.*;
import java.awt.event.*;
import java.awt.image.*;
import java.io.*;

import javax.imageio.*;
import javax.swing.*;
import javax.swing.border.*;
import javax.swing.text.*;

import test.util.*;

public final class TestSwing
{
	private static void print(JTextPane textpane, String html)
	{
		textpane.setContentType("text/html");
		textpane.setText(html);
	}
	private static JTextPane newtextdisplay()
	{
		JTextPane disp = new JTextPane();
		disp.setFocusable(false);	// make not focusable (and not editable)
		disp.setBackground(null);	// make transparent
		DefaultCaret caret = new DefaultCaret();
		caret.setUpdatePolicy(DefaultCaret.NEVER_UPDATE);
		disp.setCaret(caret);		// stop scrollpane from tracking the caret in (disp)
		return disp;
	}
	private final Dimension winsize=new Dimension(840,770);
	private final int cellwidth=49;
	private final int cellspacing=4;
	private final int statusheight=70;
	private final int dbgheight=35;
	private final int boxwidth=cellwidth+cellspacing;
	private final Dimension boxsize=new Dimension(boxwidth,boxwidth);
	private final Dimension cellsize=new Dimension(cellwidth,cellwidth);
	private final JFrame win=new JFrame();
	private final JPanel game=new JPanel();
	private final JPanel board=new JPanel();
	private final JPanel control=new JPanel();
	private final ButtonGroup inputmeeple=new ButtonGroup();
	private final JRadioButton inputheart=new JRadioButton("Heart");
	private final JRadioButton inputteddy=new JRadioButton("Teddy");
	private final JCheckBox inputjump=new JCheckBox("Allow jump");
	private final JTextField inputn=new JTextField(7);
	private final JTextPane status=newtextdisplay();
	private final JTextPane dbg=newtextdisplay();
	private final JPanel meeple=new JPanel();
	private final JComponent heart,teddy;
	private JPanel[][] cells;
	private int n=10;
	private int p,q;
	public TestSwing()
	{
		// Make window //
		win.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
		win.setPreferredSize(winsize);
		// Make game in a scroll-pane //
		win.add(new JScrollPane(game));
		game.setFocusable(true);	// make (game) have the initial input focus
		game.setLayout(new GridBagLayout());
		GridBagConstraints gbc=new GridBagConstraints();
		gbc.ipadx=6;	// inner padding horizontal 3px on both sides
		gbc.ipady=6;	// inner padding vertical 3px on both sides
		gbc.gridx=1;	// grid position column 1
		gbc.gridy=1;	// grid position row 1
		// Add board //
		game.add(board,gbc);	// add (board) to (game) according to (gbc)
		gbc.gridy++;
		// Add control //
		control.setLayout(new GridBagLayout());
		{
			GridBagConstraints gbc2=new GridBagConstraints();
			gbc2.gridx=1;
			gbc2.gridy=1;
			// Input meeple type //
			control.add(inputheart,gbc2);
			gbc2.gridx++;
			control.add(inputteddy,gbc2);
			gbc2.gridx++;
			inputmeeple.add(inputheart);
			inputmeeple.add(inputteddy);
			DefaultListener inputmeepleaction=new DefaultListener()
			{
				public void actionPerformed(ActionEvent e) { updatemeeple(); }
			};
			inputheart.addActionListener(inputmeepleaction);
			inputteddy.addActionListener(inputmeepleaction);
			inputheart.setSelected(true);
			// Space //
			control.add(new JLabel("   "),gbc2);
			gbc2.gridx++;
			// Jump option //
			control.add(inputjump,gbc2);
			gbc2.gridx++;
			inputjump.setSelected(true);
			// Space //
			control.add(new JLabel("   "),gbc2);
			gbc2.gridx++;
			// Input board size //
			control.add(new JLabel("Board size:   "),gbc2);
			gbc2.gridx++;
			inputn.setText(""+n);
			control.add(inputn,gbc2);
			gbc2.gridx++;
			// Space //
			control.add(new JLabel("   "),gbc2);
			gbc2.gridx++;
			// Go button //
			JButton go=new JButton("Go!");
			control.add(go,gbc2);
			gbc2.gridx++;
			go.addActionListener(
				new DefaultListener()
				{
					public void actionPerformed(ActionEvent e)
					{
						init();
					}
				}
			);
		}
		game.add(control,gbc);
		gbc.gridy++;
		// Add status //
		game.add(status,gbc);
		gbc.gridy++;
		// Add dbg //
		game.add(dbg,gbc);
		gbc.gridy++;
		// Display window //
		win.pack();	// packs the contents of (win)
		win.setLocationRelativeTo(null);	// put (win) in the center of the screen
		win.setVisible(true);
		// Get heart //
		heart=new JLabel("<html><div style='font-size: 42; color: #f0f;'>❤</div></html>");
		heart.setBorder(BorderFactory.createEmptyBorder(-7,-1,0,-1));	// to crop
		// Get teddy //
		BufferedImage teddyimg=null;
		try { teddyimg=ImageIO.read(new File("src/test/img/teddy.png")); } catch(IOException e) { };
		if( teddyimg!=null )
		{
			teddy=new JLabel(new ImageIcon(teddyimg.getScaledInstance(42,42,Image.SCALE_SMOOTH)));
		}
		else
		{
			teddy=new JLabel("🧸",SwingConstants.CENTER);
			teddy.setFont(new Font("Segoe UI Emoji",Font.PLAIN,35));
			teddy.setBorder(BorderFactory.createEmptyBorder(7,0,0,0));	// to deal with the broken font
			teddy.setForeground(new Color(0,204,0));
		}
		// Make meeple //
		meeple.setBackground(null);
		updatemeeple();
		// Init //
		init();
		// Remove focus on click outside the board and control //
		Toolkit.getDefaultToolkit().addAWTEventListener(
			new AWTEventListener()
			{
				public void eventDispatched(AWTEvent e)
				{
					if( e instanceof MouseEvent && e.getID()==MouseEvent.MOUSE_PRESSED )
					{
						Object src=e.getSource();
						if( src instanceof Component )
						{
							Component component=(Component)src;
							boolean clickboard=board.isAncestorOf(component);
							boolean clickcontrol=control.isAncestorOf(component);
							print(dbg,"clicked on "+(clickboard?"board":clickcontrol?"control":"something else"));
							if( clickboard || clickcontrol ) return;
							game.requestFocus();
						}
					}
				}
			}
		,AWTEvent.MOUSE_EVENT_MASK);
		// Make key listener //
		KeyboardFocusManager.getCurrentKeyboardFocusManager().addKeyEventDispatcher(
			new KeyEventDispatcher()
			{
				public boolean dispatchKeyEvent(KeyEvent e)
				{
					Component component=e.getComponent();	// usually the currently focused component
					int code=e.getKeyCode();
					int mod=e.getModifiersEx();
					boolean ctrl=0<(mod&KeyEvent.CTRL_DOWN_MASK);
					boolean shift=0<(mod&KeyEvent.SHIFT_DOWN_MASK);
					boolean alt=0<(mod&KeyEvent.ALT_DOWN_MASK);
					String key=(ctrl?"ctrl ":"")+(shift?"shift ":"")+(alt?"alt ":"")+code;
					if( e.getID()==KeyEvent.KEY_PRESSED )
					{
						print(dbg,"pressed "+key);
						// Control keys //
						if( key.equals("ctrl 78") ) init();	// initializes on Ctrl+N
						if( control.isAncestorOf(component) )
						{
							if( key.equals("27") ) game.requestFocus();	// to remove focus from form elements
							if( key.equals("10") ) init();	// initalizes on Enter within (control)
							if( ( code==38 || code==40 ) && component instanceof JTextField ) return true;	// gobbles up/down keys in JTextField
							return false;	// do not process key
						}
						// Game keys //
						int dx=0;
						int dy=0;
						if( !ctrl && !shift && !alt )
						{
							if( code==37 ) dy=-1;
							if( code==38 ) dx=-1;
							if( code==39 ) dy=1;
							if( code==40 ) dx=1;
							if( dx!=0 || dy!=0 )
							{
								move(dx,dy);
								return true;
							}
						}
					}
					return false;	// do not process key
				}
			}
		);
	}
	private void init()
	{
		// Get board size //
		try { n=Integer.parseInt(inputn.getText()); } catch(NumberFormatException e) { }
		// Make board //
		cells=new JPanel[n][n];
		board.removeAll();
		board.setLayout(new GridBagLayout());
		board.setBackground(Color.black);
		GridBagConstraints gbc=new GridBagConstraints();
		gbc.ipadx=2;
		gbc.ipady=2;
		for(int a=0;a<n;a++) for(int s=0;s<n;s++)
		{
			// Make board cell //
			JPanel cell=new JPanel();
			cells[a][s]=cell;
			cell.setMinimumSize(cellsize);
			cell.setPreferredSize(cellsize);
			cell.setBackground(null);
			cell.setLayout(new GridBagLayout());
			JPanel box=new JPanel();
			box.setPreferredSize(boxsize);
			box.setLayout(new GridBagLayout());
			box.setBorder(new BevelBorder(BevelBorder.LOWERED));
			box.add(cell);	// put the (cell) into a bigger (box) to make cell spacing and borders
			gbc.gridx=s;
			gbc.gridy=a;
			board.add(box,gbc);
			box.setBackground( a%2==s%2 ? Color.blue : Color.orange );
			// Make mouse listener for board cell //
			final int x=a,y=s;	// needed because we cannot use (a),(s) inside the new DefaultListener
			box.addMouseListener(
				new DefaultListener()
				{
					public void mousePressed(MouseEvent e)
					{
						if( e.getButton()==1 )
						{	// left-button
							if( inputjump.isSelected()==false ) return;
							jump(x,y);
							print(status,"<div style='text-align: right;'>Moved to ("+x+","+y+")</div>");
							game.requestFocus();	// to remove focus from form elements
						}
					}
				}
			);
		}
		int boardwidth=board.getPreferredSize().width;
		// Resize status //
		status.setPreferredSize(new Dimension(boardwidth,statusheight));
		// Resize dbg //
		dbg.setPreferredSize(new Dimension(boardwidth,dbgheight));
		// Start the game //
		jump(n/2,n/2);
		print(status,"<div style='text-align: center;'><b>Ready!</b><br>Press an arrow key or click a cell to <i>move</i>!</div>");
		game.requestFocus();	// to remove focus from form elements
		// Do time-consuming computation //
		new SwingWorker<Void,String>()
		{
			public Void doInBackground()
			{
				try { Thread.sleep(14000); } catch(InterruptedException e) { }// put calculation logic here to make sure it runs on diff thread
				return null;
			}
			public void done()
			{
				// JDialog dialog=new JDialog(win,true);
				// dialog.setMinimumSize(new Dimension(140,70));
				// dialog.setLocationRelativeTo(win);
				// dialog.add(new JLabel("Woke Up!"));// random popup after 14s
				// dialog.setVisible(true);
				// int cont=JOptionPane.showConfirmDialog(win,"Pick one!","Continue?",JOptionPane.YES_NO_OPTION);
				// if( cont==JOptionPane.NO_OPTION ) win.dispose(); // asking user to close window after 14s 
			}
		}.execute();
	}
	private void jump(int x,int y)
	{
		p=x;
		q=y;
		cells[p][q].add(meeple);	// also removes (meeple) from its previous parent component if any
		board.revalidate();	// redoes the layout of (board)
		board.repaint();	// redraws the contents of (board)
	}
	private void move(int dx,int dy)
	{
		//jump((p+dx+n)%n,(q+dy+n)%n);
		int p2=p+dx;
		int q2=q+dy;
		if( p2<0 || p2>=n || q2<0 || q2>=n ) return;
		jump(p2,q2);
		print(status,"<div style='text-align: left;'>Moved by ("+dx+","+dy+")</div>");
	}
	private void updatemeeple()
	{
		meeple.removeAll();
		if( inputheart.isSelected() ) meeple.add(heart);
		if( inputteddy.isSelected() ) meeple.add(teddy);
		meeple.revalidate();	// redoes the layout of (meeple)
		meeple.repaint();		// redraws the contents of (meeple)
		print(status,"<div style='text-align: center;'>Updated meeple!</div>");
	}
	public static void main(String[] args)
	{
		SwingUtilities.invokeLater( new Runnable() { public void run() { new TestSwing(); } } );
	}
}
