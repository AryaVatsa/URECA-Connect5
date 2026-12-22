package test;
// overall version: threat count diff is used as score, all threats have same weightage for now
// tries to maximise its threats - enemy threats which i assume will make it quite aggressive 
// i dont seem to be able to win it right now even with just three moves thinking
// but im also not rlly thinking and just blocking threats its too late
import java.awt.*;
import java.awt.event.*;
import java.awt.image.*;
import java.io.*;
import java.util.ArrayList;

import javax.imageio.*;
import javax.swing.*;
import javax.swing.border.*;
import javax.swing.text.*;

import test.util.*;

public final class Connect5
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
	private final Dimension winsize=new Dimension(900,770);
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
	
	private final JTextField inputm=new JTextField(3);
	private final JTextField inputn=new JTextField(3);
	private final JTextField inputstate=new JTextField(40);
	private boolean replaying=false; // turn off bot when replay=True
	private final JCheckBox botp1=new JCheckBox("Bot P1");
	private final JCheckBox botp2=new JCheckBox("Bot P2",true);
	// per bot settings, read from the gui once at the start of each botmove (see loadBotSettings), never inside eval
	private final int defaultbotdepth=8;
	private final JTextField depthp1=new JTextField(""+defaultbotdepth,2);
	private final JTextField depthp2=new JTextField(""+defaultbotdepth,2);
	private final int defaultmaxext=8;
	private final JTextField extp1=new JTextField(""+defaultmaxext,2);
	private final JTextField extp2=new JTextField(""+defaultmaxext,2);
	private final JCheckBox abp1=new JCheckBox("Alpha-beta",true);
	private final JCheckBox abp2=new JCheckBox("Alpha-beta",true);
	private final JCheckBox qsp1=new JCheckBox("Quiescence",true);
	private final JCheckBox qsp2=new JCheckBox("Quiescence",true);
	private final JCheckBox hashp1=new JCheckBox("Hash table",true);
	private final JCheckBox hashp2=new JCheckBox("Hash table",true);
	private final JTextPane status=newtextdisplay();
	private final JTextPane dbg=newtextdisplay();
	
	private Icon teddyicon;
	private JPanel[][] cells;
	private int m=10,n=15;
	//private int p,q;
	private int[][] boardstate;
	private int[] top;// row a piece would land in for each col, -1 if full

	private int[][] threat1;// player 1 all threats with weights 
	private int[][] threat2;
	private int[][] four1; // player 1, 4 piece threats (no weihts just 0/1)
	private int[][] four2;

	private final int weightGrounded=4; // changeable weights
	private final int weightOneBelow=19;
	private final int weightTwoBelow=7;

	private final int[] threatBase={0,0,0,1000,7250,7250};
	// extra scores on top of the threat values (all tunable, 0 switches that term off)
	private final int floatTwoFourBonus=19500;		// a 4 threat with exactly two empty cells below it (see patternScore)
	private final int aboveEnemyFourPercent=30;		// % of a threat's value lost when it sits right above an enemy 4 threat (see patternScore)
	private int[] fourCount=new int[3];				// fourCount[p]: number of cells on p's four board, lets evalPos skip the column scan when nobody has a 4 threat

	private int threatValp1=0; // running sum of p1 threat values 
	private int threatValp2=0;

	private final Color threatcolor1=new Color(255,190,255);
	private final Color threatcolor2=new Color(190,255,190);
	private final Color threatcolorboth=new Color(255,220,120);

	private int currentplayer=1;
	private int turncount = 1;// tracks turns start from 1
	private int movesThisTurn = 0;// when moves==2 make turn+=1 and move=0
	private ArrayList<int[]> moves = new ArrayList<int[]>();// turncount/moveCounter can be a proxy for current pointer, moves stored like [[x, y], [x, y], [x, y],...]
	// need to edit move and turn counters with redo undo to keep track of turns since dont want another nesting in the turn storage too complex
	// when redoing, place() will take care of currentplayer so we js need to track turncount
	// undo shld be ez js replace with 0 and delete pic
	private int endPointer = 0; // points to the last index in moves that is available in this timeline of redo undo 
	// once currentpointer==end pointer, dont allow redo anymore and start replacing coords ahead in place()
	// if place() tries to put smth that is diff from the coord ahead of currPtr then move endPtr to currPtr
	// when undo just move turncounter/moveCounter back (if move==0 turn-=1 and move=2)
	private boolean gameover=false;
	private ArrayList<ArrayList<int[]>> threatchanges=new ArrayList<ArrayList<int[]>>();
	// settings of the bot that is thinking right now, copied from the gui by loadBotSettings() before eval starts
	private int botdepth=defaultbotdepth;
	private boolean useAlphaBeta=true;	// off = plain negamax, window never narrows and nothing is cut off
	private boolean useQuiescence=true;	// off = forced blocks no longer extend the search (depth only goes up by 2 per turn)
	private boolean useHash=false;		// transposition table switch of the bot thinking now
	private TT tt=null;					// table of the bot thinking now, null when its hash switch is off
	private TT tt1=null,tt2=null;		// one table per bot, made the first time that bot searches with hash on, kept between its moves
	// zobrist keys: hash1 (32 bit) picks the slot, hash2 (64 bit) confirms it, they use independent random numbers
	private int[][][] z1;				// [row][col][player]
	private long[][][] z2;
	private int zside1,zqs1;			// xored in when player 2 is to move / when quiescence is off (entries made under another rule must not match)
	private long zside2,zqs2;
	private int hash1=0;				// keys of the pieces on the board, kept up to date by set/unset (the only places the board changes)
	private long hash2=0;
	private int ttm=-1,ttn=-1;			// board size the keys/tables were made for
	private int maxExtension=defaultmaxext; // most extra levels (pieces) forced blocks can add past botdepth, set per bot from the gui
	private int lastext1=-1,lastext2=-1;	// max extension each bot's table was last used with (a table made under another cap is thrown away)
	// usually get infinte recursion if dont cap quiesence cos both can keep making threats (infinite until all possible moves are exhausted )

	// when doing weighted scores can increase this 
	private final int winscore=100000000;
	// maybe make it scale with boardsize cos my threat - oppthreat scales with it so migh overtake at large boards
	private int bestfirst=-1;
	private int bestsecond=-1;

	// bot threading: eval runs on a background thread and works directly on the board arrays,
	// so while botworker!=null nothing else is allowed to change them
	private SwingWorker<Integer,Void> botworker=null;	// only touched on the UI thread
	private java.util.concurrent.CountDownLatch botfinished;	// opens when the background search has really stopped
	private volatile boolean stopsearch=false;			// UI thread asks the search to give up
	private static final class SearchStopped extends RuntimeException {}

	// provided template code edited for conecct5
	public Connect5()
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
			
			// Input board size //
			control.add(new JLabel("Board size:   "),gbc2);
			gbc2.gridx++;
			inputm.setText(""+m);
			control.add(inputm,gbc2);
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
			gbc2.gridx++;
			control.add(botp1,gbc2);
			gbc2.gridx++;
			control.add(botp2,gbc2);
			DefaultListener botcheck=new DefaultListener()
			{
				public void actionPerformed(ActionEvent e)
				{
					game.requestFocus();
					maybeBotMove();
				}
			};
			botp1.addActionListener(botcheck);
			botp2.addActionListener(botcheck);
			gbc2.gridx++;
			control.add(new JLabel("   "),gbc2);
			gbc2.gridx++;
			JButton save=new JButton("Save");
			control.add(save,gbc2);
			gbc2.gridx++;
			save.addActionListener(
				new DefaultListener()
				{
					public void actionPerformed(ActionEvent e)
					{
						String s=saveState();
						inputstate.setText(s);
						System.out.println(s);
						game.requestFocus();
					}
				}
			);
			control.add(inputstate,gbc2);
			gbc2.gridx++;
			JButton load=new JButton("Load");
			control.add(load,gbc2);
			gbc2.gridx++;
			load.addActionListener(
				new DefaultListener()
				{
					public void actionPerformed(ActionEvent e)
					{
						loadState(inputstate.getText());
						game.requestFocus();
					}
				}
			);
			// Bot settings row, P1 and P2 separately (inside control so key and click handling treat it like the other inputs) //
			JPanel botopts=new JPanel(new GridLayout(2,1,0,0)); // one row per bot so it fits the window
			JPanel botrow1=new JPanel(new FlowLayout(FlowLayout.CENTER,6,2));
			JPanel botrow2=new JPanel(new FlowLayout(FlowLayout.CENTER,6,2));
			addBotOptions(botrow1,"P1",depthp1,extp1,abp1,qsp1,hashp1);
			addBotOptions(botrow2,"P2",depthp2,extp2,abp2,qsp2,hashp2);
			botopts.add(botrow1);
			botopts.add(botrow2);
			GridBagConstraints gbc3=new GridBagConstraints();
			gbc3.gridx=1;
			gbc3.gridy=2;
			gbc3.gridwidth=GridBagConstraints.REMAINDER;
			control.add(botopts,gbc3);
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
	
		BufferedImage teddyimg=null;
		try { teddyimg=ImageIO.read(new File("src/test/img/teddy.png")); } catch(IOException e) { };
		if( teddyimg!=null )
		{
			teddyicon=new ImageIcon(teddyimg.getScaledInstance(42,42,Image.SCALE_SMOOTH));
		}// just reuse imageicon intead of making new jcomponent every time 
		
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
							if( key.equals("10") )	// Enter within (control)
							{
								if( component==depthp1 || component==depthp2 || component==extp1 || component==extp2 ) game.requestFocus();	// depth / extension boxes just accept the value
								else init();	// initalizes
							}
							if( ( code==38 || code==40 ) && component instanceof JTextField ) return true;	// gobbles up/down keys in JTextField
							return false;	// do not process key
						}
						// Game keys //
						if( key.equals("85") )// press u to undo
						{
							undo();
							return true;
						}
						if( key.equals("82") ) //press r to redo
						{
							redo();
							return true;
						}
						if( key.equals("69") )
						{
							//eval(2,currentplayer);
							System.out.println("Bot take over for one turn...");
							botmove(); // call eval can use this on p1 turn to get "optimal" moves for urself
							return true;
						}
						
					}
					return false;	// do not process key
				}
			}
		);
	}
	private void init()
	{
		stopBot(); // must be first, a running search is still using the old board
		chgTop=0;  // a stopped search leaves entries in the threat log
		// Get board size //
		try
		{
			m=Integer.parseInt(inputm.getText());
			n=Integer.parseInt(inputn.getText());
		} catch(NumberFormatException e) { }
		boardstate=new int[m][n];
		buildZobrist(); // new empty board, keys start at 0
		buildWindows(); // window table and counters for this board size
		top=new int[n];
		java.util.Arrays.fill(top,m-1);// every col starts empty so the next piece lands on the bottom row
		threat1=new int[m][n];
		threat2=new int[m][n];
		four1=new int[m][n];
		four2=new int[m][n];
		fourCount=new int[3];

		threatValp1=0;
		threatValp2=0;

		currentplayer=1;
		turncount = 1;
		movesThisTurn = 0;
		gameover=false;
		moves.clear(); // dont want random redos when restatig game
		endPointer=0;
		threatchanges.clear();
		// Make board //
		cells=new JPanel[m][n];
		board.removeAll();
		board.setLayout(new GridBagLayout());
		board.setBackground(Color.black);
		GridBagConstraints gbc=new GridBagConstraints();
		gbc.ipadx=2;
		gbc.ipady=2;
		for(int a=0;a<m;a++) for(int s=0;s<n;s++)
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
			box.setBackground( Color.WHITE );
			// Make mouse listener for board cell //
			final int y=s;	// needed because we cannot use (a),(s) inside the new DefaultListener
			box.addMouseListener(
				new DefaultListener()
				{
					public void mousePressed(MouseEvent e)
					{
						if(e.getButton()==1)
						{	// left-button
							if( botworker==null ) place(y, currentplayer);// just give me column is enough (ignored while bot thinks)
							game.requestFocus();	// to remove focus from form elements
						}
					}
				}
			);
		}
		for(int s=0;s<n;s++) // add col number to make it easy to see 
		{
			JLabel idx=new JLabel(""+s,SwingConstants.CENTER);
			idx.setForeground(Color.WHITE);
			idx.setPreferredSize(new Dimension(boxwidth,20));
			gbc.gridx=s;
			gbc.gridy=m;
			board.add(idx,gbc);
		}
		int boardwidth=board.getPreferredSize().width;
		// Resize status //
		status.setPreferredSize(new Dimension(boardwidth,statusheight));
		// Resize dbg //
		dbg.setPreferredSize(new Dimension(boardwidth,dbgheight));
		// Start the game //
		//jump(n/2,n/2);
		board.revalidate();
		board.repaint();
		print(status,"<div style='text-align: center;'><b>Ready!</b><br>Player 1 (Heart) starts. Click a cell to <i>place</i>!</div>");
		game.requestFocus();	// to remove focus from form elements
	}

    private int currentPointer()
	{
		return (turncount-1)*2+movesThisTurn;
	} // dont have to keep doing logic with pointer just +- turns and moves for undo redo then this will update 
	


	// ===================== window table =====================
	// every 5 cell line on the board is a "window". wcnt counts each player's pieces in each window, kept up to date by put/unset (the only
	// places the board changes). A window can only be a threat / instant win when it has 3+ pieces of one player and none of the other, so
	// everything that used to walk the 5 cells of a window now just reads two counters (same windows, same order, same answers)
	private int nw;				// number of windows
	private int[][] wrow,wcol;	// wrow[w][k],wcol[w][k]: cell k (0..4, from the start of the window) of window w
	private boolean[] wvert;	// window runs down a column
	private int[][] cellWins;	// cellWins[row*n+col]: windows through that cell, in the order the old loops visited them (dirs, then start -4..0)
	private int[][] wcnt;		// wcnt[p][w]: pieces of player p in window w (p=1,2)
	private int[] hot=new int[3];	// hot[p]: number of windows with 3+ of p's pieces and none of the enemy's, 0 means p has no threats at all
	private ArrayList<int[]> allPairs=new ArrayList<int[]>(); // every unique pair of cols, shared by all nodes (read only)
	private void buildWindows()
	{
		int[][][] id=new int[4][m][n];
		int count=0;
		for(int d=0;d<4;d++)
			for(int sx=0;sx<m;sx++)
				for(int sy=0;sy<n;sy++)
				{
					int ex=sx+4*DIRS[d][0], ey=sy+4*DIRS[d][1];
					id[d][sx][sy]=( ex>=0 && ex<m && ey>=0 && ey<n ) ? count++ : -1;
				}
		nw=count;
		wrow=new int[nw][5];
		wcol=new int[nw][5];
		wvert=new boolean[nw];
		for(int d=0;d<4;d++)
			for(int sx=0;sx<m;sx++)
				for(int sy=0;sy<n;sy++)
				{
					int w=id[d][sx][sy];
					if( w<0 ) continue;
					wvert[w]=( DIRS[d][1]==0 );
					for(int k=0;k<5;k++)
					{
						wrow[w][k]=sx+k*DIRS[d][0];
						wcol[w][k]=sy+k*DIRS[d][1];
					}
				}
		cellWins=new int[m*n][];
		for(int x=0;x<m;x++)
			for(int y=0;y<n;y++)
			{
				ArrayList<Integer> list=new ArrayList<Integer>();
				for(int d=0;d<4;d++)
					for(int start=-4;start<=0;start++)
					{
						int sx=x+start*DIRS[d][0], sy=y+start*DIRS[d][1];
						int ex=sx+4*DIRS[d][0], ey=sy+4*DIRS[d][1];
						if( sx<0 || sx>=m || sy<0 || sy>=n || ex<0 || ex>=m || ey<0 || ey>=n ) continue;
						list.add(id[d][sx][sy]);
					}
				cellWins[x*n+y]=new int[list.size()];
				for(int i=0;i<list.size();i++) cellWins[x*n+y][i]=list.get(i);
			}
		wcnt=new int[3][nw];
		hot=new int[3];
		landScratch=new boolean[n];
		stackScratch=new boolean[n];
		landListScratch=new int[n];
		allPairs=new ArrayList<int[]>();
		for(int first=0;first<n;first++)
			for(int second=first;second<n;second++) allPairs.add(new int[] {first,second});

		// move ordering tables: cols from the middle outwards, and one shared pair for every (first,second) in either order
		midOrder=new int[n];
		for(int i=0;i<n;i++) midOrder[i]=(n-1)/2+( i%2==1 ? (i+1)/2 : -(i/2) );
		pairTable=new int[n][n][];
		for(int a=0;a<n;a++)
			for(int b=0;b<n;b++) pairTable[a][b]=new int[] {a,b};
		colScores=new int[n];
		colOrder=new int[n];
		colRank=new int[n];
	}
	// drops a piece in col. returns -1 if the col is full, else (row<<1)|1 if that piece made five in a row, (row<<1) if not
	private int put(int col,int player)
	{
		int row=top[col];
		if( row<0 ) return -1;// col full
		boardstate[row][col]=player;
		hash1^=z1[row][col][player];
		hash2^=z2[row][col][player];
		top[col]--;
		int win=0;
		int[] mine=wcnt[player];
		int[] theirs=wcnt[3-player];
		for(int w : cellWins[row*n+col])
		{
			int c=++mine[w];
			if( c==5 ) win=1; // all 5 cells of a window are mine: five in a row (a longer run always contains such a window through this cell)
			if( theirs[w]==0 ) { if( c==3 ) hot[player]++; }
			else if( c==1 && theirs[w]>=3 ) hot[3-player]--; // this piece blocks one of the enemy's threat windows
		}
		return (row<<1)|win;
	}
	// gui version of put: {row, win}
	private int[] set(int col, int player)
	{
		int r=put(col,player);
		if( r<0 ) return new int[] {-1,0};
		return new int[] {r>>1, r&1};
	}
	
// note that machine undo does not need all the turn logic since we are handling turns by hardcoding nested loops into the recursion so all that excess logic is unnecessaryy 

	private void unset(int row, int col){//used by machine and gui undo
		int p=boardstate[row][col]; // whose piece is being taken back
		hash1^=z1[row][col][p];
		hash2^=z2[row][col][p];
		boardstate[row][col] = 0;
		top[col] = row;// the removed piece was the top of its stack, so its row is the landing row again
		int[] mine=wcnt[p];
		int[] theirs=wcnt[3-p];
		for(int w : cellWins[row*n+col])
		{
			int c=mine[w]--; // count before taking it back
			if( theirs[w]==0 ) { if( c==3 ) hot[p]--; }
			else if( c==1 && theirs[w]>=3 ) hot[3-p]++; // enemy's threat window is open again
		}
	}
	//
	private void undo()// these are not used by our machine they are just for gui
	{
		if( botworker!=null ) return; // bot is thinking
		int cp=currentPointer();
		if(cp==0) return;
		int[] last = moves.get(cp-1); // find prev move
		int x=last[0];
		int y=last[1];
		unset(x,y); // undo the move 
		//showThreats(updateThreats(x,y));
		ArrayList<int[]> changes=threatchanges.get(cp-1);
		undoThreats(changes);
		showThreats(changes);
		cells[x][y].removeAll(); 
		board.revalidate();
		board.repaint();
		if(movesThisTurn==0)// this means the move we undid was prev players move not current players move so change turn and player
		{
			movesThisTurn=2;
			turncount--;
			currentplayer=(currentplayer%2)+1; 
		}
		movesThisTurn--;
		gameover=false; // no need check if true just make false is prb faster
		print(status,"<div style='text-align: center;'>Undid move at Row: "+x+", Col: "+y+". Player "+currentplayer+" to move</div>");
	}
	private String saveState()
	{
		String sb = m + "," + n + ":";
		int cp=currentPointer();
		for(int i=0;i<cp;i++) // add all previous moves to the string to be copied and stored manually
		{
			if( i>0 ) sb+=" ";
			sb+=moves.get(i)[1];
		}
		return sb;
	}
	private void loadState(String s) // assume savestate formatting
	{
		s=s.trim();
		int colon=s.indexOf(':');
		if( colon<0 ) return;
		String[] size=s.substring(0,colon).split(",");
		String rest=s.substring(colon+1).trim();
	
		inputm.setText(size[0].trim()); 
		inputn.setText(size[1].trim());
		init();
		replaying=true;
		if( !rest.isEmpty() )
		{
			for(String tok : rest.split(" "))
			{
				int col;
				col=Integer.parseInt(tok); 
				if( col<0 || col>=n ) break;
				place(col,currentplayer);
				if( gameover ) break;
			}
		}
		replaying=false;
		print(status,"<div style='text-align: center;'>Loaded "+currentPointer()+" moves. Player "+currentplayer+" to move</div>");
	}
	private void redo()
	{
		if( botworker!=null ) return; // bot is thinking
		int cp=currentPointer();
		if(cp>=endPointer){return;}// means there was nothing undone so nothing to redo
		int[] next = moves.get(cp);
		replaying = true;
		place(next[1],currentplayer);
		replaying=false;
	}
		private void place(int y, int player) // replace old jump function we want add new not move existing
	{
		if( gameover ) return;

		int[] result=set(y,player);
		int x=result[0];
		if( x==-1 ) return;//means that col was full 
		//showThreats(updateThreats(x,y));
		ArrayList<int[]> changes=updateThreats(x,y,player);
		showThreats(changes);
		boolean won=(result[1]==1);
		
		int cp=currentPointer();
		if( cp>=endPointer || moves.get(cp)[0]!=x || moves.get(cp)[1]!=y )// if nothing has been undone OR move made is diff from undone move
		{
			if( cp<moves.size() ){
                moves.set(cp, new int[] {x,y}); // edit the next move in the list
            }
			else {moves.add(new int[] {x,y});} // or just add to list
			endPointer=cp+1; // no need update cp cos itll call again next time to get correct one
		}
		// add undo redo logic in threatboard ass well 
		if( cp<threatchanges.size() ) {threatchanges.set(cp,changes);}
		else {threatchanges.add(changes);} // same as above 
		movesThisTurn++;
		cells[x][y].add(makepiece(player)); // make new and add, dont just jump
		board.revalidate(); 
		board.repaint();

		if(won)
		{
			gameover=true;
			print(status,"<div style='text-align: center;'><b>Player "+player+" wins!</b></div>");
		}
		else if( cp+1==m*n ) // all filled end game
		{
			gameover=true;
			print(status,"<div style='text-align: center;'><b>Draw!</b></div>");
		}
		else
		{
			if (movesThisTurn==2){
				movesThisTurn=0;
				turncount++;
				currentplayer = (currentplayer%2) + 1;
			}
            print(status,"<div style='text-align: center;'>Player "+player+" placed at Row: "+x+", Col: "+y+". Player "+currentplayer+" to move</div>");


//			  }
			if( botChecked(currentplayer) && movesThisTurn==0 && replaying==false) {
				System.out.println("Bot Thinking...");
				botmove();
			}
			// ready to call the bot whenevr player1 finishes turn
		}
	}

	private void showThreats(ArrayList<int[]> changes) // just add this to make it easier for me to play the game :)
	{
		for(int[] c : changes)
		{
			int x=c[1];
			int y=c[2];
			int t1=threat1[x][y];
			int t2=threat2[x][y];
			Color color=null;
			if( t1>0  && t2>0 ) color=threatcolorboth;
			else if( t1>0 ) color=threatcolor1;
			else if( t2>0 ) color=threatcolor2;
			cells[x][y].setBackground(color);
		}
	}

	private static final int[][] DIRS={{1,0},{0,1},{1,1},{1,-1}}; // vertical, horizontal, two diagonals (the other 4 are the negatives)
	private int[][] threatboard(int player)//return the correct threatboard for current player
	{
		return player==1?threat1:threat2;
		// prb couldve used an array that i can index array[1] = p1
		// but that wld be array of arrays of arrays feels too complex in case smth needs to be changed later on
	}
	private int[][] fourboard(int player)// the 4 threat board of the player
	{
		return player==1?four1:four2;
	}

private int threatWeight(int row,int col)
	{
		int empty=top[col]-row;// how many empty cells below this cell 
		if( empty==0 ) return weightGrounded;
		if( empty==1 ) return weightOneBelow;
		return weightTwoBelow; // two below empty cells below and more just weight the same cos unreachable in a single turn let alpha beta search handle the rest
	}
	// a 3 window like X x x x _ _ is pointless if one of its empty cells already wins (filling it wins game and blocking it kills this window, other cell doesnt matter, )

	private boolean windowHasFour(int[][] fb,int w)// true if any empty cell in window w is a 4 threat cell for the owner of fourBoard (fb)
	{
		int[] wr=wrow[w], wc=wcol[w];
		for(int k=0;k<5;k++)
			if( boardstate[wr[k]][wc[k]]==0 && fb[wr[k]][wc[k]]!=0 ) return true;
		return false;
	}


// last time used isThreat since each cell stores weight and thats it now we store product of base and weight 
// 

	private int threatValue(int x,int y,int player)
	{
		if( boardstate[x][y]!=0 ) return 0;
		int bestbase=0; // the biggest base of any window through this cell, one cell is only worth its best window (blocking one blocks both)
		int[][] fb=fourboard(player);
		int[] mine=wcnt[player];
		int[] theirs=wcnt[3-player];
		for(int w : cellWins[x*n+y])
		{
			int c=mine[w];
			if( c<3 || theirs[w]!=0 ) continue; // needs 3+ of mine and no enemy piece
			// a 3 window that already has a 4 threat cell somewhere else is "useless" (see explanation in windowHasFour())
			if( threatBase[c]>bestbase && !(c==3 && windowHasFour(fb,w)) ) bestbase=threatBase[c];
		}
		return bestbase*threatWeight(x,y);
	}

	// always try not hardcode +-1 cos later on i want to add weights to the threats 

	// every change to the threat boards is logged as 4 ints {type,x,y,delta} in one array, a call returns where its changes start and
	// undoThreats(mark) pops back to there (calls nest like a stack: second move is undone before the first). no allocation per call.
	private final int[] threeWins=new int[32]; // scratch for updateThreatsLog
	private final int[] newFours=new int[32]; // scratch for updateThreatsLog, cells that just became 4 threats
	private int[] chg=new int[1<<16];
	private int chgTop=0;
	private void logChange(int type,int x,int y,int delta)
	{
		if( chgTop+4>chg.length ) chg=java.util.Arrays.copyOf(chg,chg.length*2);
		if( type>2 ) fourCount[type-2]+=delta; // four board cells are 0/1 so the sum of the deltas is the number of 4 threat cells
		chg[chgTop++]=type;
		chg[chgTop++]=x;
		chg[chgTop++]=y;
		chg[chgTop++]=delta;
	}
	private int updateThreatsLog(int x,int y,int player)
	// update threats around the recently placed cell, returns the log position the changes start at
	{
		int mark=chgTop;
		// type: 1=p1 threatboard change, 2=p2, 3=p1 fourboard change, 4=p2
		for(int p=1;p<=2;p++)
		{
			int[][] tb=threatboard(p); // remove this cell from threat
			if( tb[x][y]!=0 )
			{
				logChange(p,x,y,-tb[x][y]);
				if( p==1 ) threatValp1-=tb[x][y]; else threatValp2-=tb[x][y];
				tb[x][y]=0;
			}
			int[][] fbp=fourboard(p); // the placed cell is no longer an empty 4 threat cell
			if( fbp[x][y]!=0 )
			{
				logChange(p+2,x,y,-fbp[x][y]);
				fbp[x][y]=0;
			}
		}
		int[][] tb=threatboard(player);
		int[][] fb=fourboard(player);
		int[] cw=cellWins[x*n+y]; // windows through the new piece
		int[] mine=wcnt[player];
		int[] theirs=wcnt[3-player];
		int enemy=3-player;
		int[][] eb=threatboard(enemy);
		// one walk over those windows does three jobs. Own windows: all the 4s have to be written before any 3 is judged (a 3 window that
		// already has a 4 threat cell is useless, see windowHasFour) so 3 windows are only collected here and done afterwards.
		// Enemy windows that this piece just blocked (3+ enemy pieces, none of mine but this one): their cells might still be a threat cos of
		// another window so each is recomputed. That only touches the enemy's board so it doesnt matter when it happens relative to the own jobs.
		int[] threes=threeWins; // scratch, at most one entry per window through the cell
		int nthree=0;
		int nfour=0;
		for(int w : cw)
		{
			int t=theirs[w];
			int cnt=mine[w];
			if( t==0 )
			{
				if( cnt==3 ) { threes[nthree++]=w; continue; }
				if( cnt<4 ) continue;
				for(int k=0;k<5;k++) // 4 window: look thru it and make its empty cell a 4 threat
				{
					int cx=wrow[w][k];
					int cy=wcol[w][k];
					if( boardstate[cx][cy]==0 )
					{
						if( fb[cx][cy]==0 ) // the one empty cell of a 4 window is a real 4 threat
						{
							logChange(player+2,cx,cy,1);
							fb[cx][cy]=1;
							newFours[nfour++]=cx*n+cy;
						}
						int wt=threatBase[cnt]*threatWeight(cx,cy);
						if( wt>tb[cx][cy] )
						{
							int delta=wt-tb[cx][cy]; // log the change so undo can come back to this threat level 
							logChange(player,cx,cy,delta);
							if( player==1 ) threatValp1+=delta; else threatValp2+=delta;
							tb[cx][cy]=wt;
						}
					}
				}
			}
			else if( t>=3 && cnt==1 )
			{
				for(int k=0;k<5;k++)
				{
					int cx=wrow[w][k];
					int cy=wcol[w][k];
					if( boardstate[cx][cy]==0 && eb[cx][cy]!=0 ) // cells that were enemy threats and still empty (so might be mine AND enemy now)
					{
						int nv=threatValue(cx,cy,enemy);
						if( nv!=eb[cx][cy] ) 
						// if new < old (cant be more since i cant ADD value to enemy threat) 
						// future may add heuristic that increases enemy value temporarily so shld check != instead of <
						// BUT we are checking enemyThreat!=0 2 lines above so heuristic that makes enemy treat go from 0 to + will still be ignored just take note 
						{
							int delta=nv-eb[cx][cy];// same thing as mine add the difference 
							logChange(enemy,cx,cy,delta);
							if( enemy==1 ) threatValp1+=delta; else threatValp2+=delta;
							eb[cx][cy]=nv;
						}
					}
				}
			}
		}
		for(int i=0;i<nthree;i++) // 3 windows, now that every 4 threat is on the board
		{
			int w=threes[i];
			if( windowHasFour(fb,w) ) continue; // ignore 3 threats that are 4 threats again see WindowhasFour explanation
			for(int k=0;k<5;k++)
			{
				int cx=wrow[w][k];
				int cy=wcol[w][k];
				if( boardstate[cx][cy]==0 )
				{
					int wt=threatBase[3]*threatWeight(cx,cy);
					if( wt>tb[cx][cy] )
					{
						int delta=wt-tb[cx][cy];
						logChange(player,cx,cy,delta);
						if( player==1 ) threatValp1+=delta; else threatValp2+=delta;
						tb[cx][cy]=wt;
					}
				}
			}
		}
		// a new 4 threat cell makes every 3 window through it useless, including windows that dont contain the new piece and
		// may have been scored on an earlier move. recompute their cells so the boards only depend on the position, not the move order
		for(int i=0;i<nfour;i++)
			for(int w : cellWins[newFours[i]])
			{
				if( mine[w]!=3 || theirs[w]!=0 ) continue;
				for(int k=0;k<5;k++)
				{
					int cx=wrow[w][k];
					int cy=wcol[w][k];
					if( boardstate[cx][cy]!=0 ) continue;
					int delta=threatValue(cx,cy,player)-tb[cx][cy];
					if( delta==0 ) continue;
					logChange(player,cx,cy,delta);
					if( player==1 ) threatValp1+=delta; else threatValp2+=delta;
					tb[cx][cy]+=delta;
				}
			}
		for(int r=x-1;r>=x-2 && r>=0;r--) // when placing a piece threats above it might get demoted 
		{// only look 2 cells up cos 3 and above all same weightage wont change 
			for(int p=1;p<=2;p++)
			{
				int[][] pb=threatboard(p);
				if( pb[r][y]==0 ) continue;
				int wt=threatValue(r,y,p);
				int delta=wt-pb[r][y]; // calc change in threat level and log that so it rolls back same logic cant js store enew value 
				if( delta==0 ) continue;
				logChange(p,r,y,delta);
				if( p==1 ) threatValp1+=delta; else threatValp2+=delta;
				pb[r][y]=wt;
			}
		}
		return mark;
	}
	private void undoThreats(int mark)// pop the log back to mark, undoing those changes (newest first)
	{
		while( chgTop>mark )
		{
			chgTop-=4;
			int type=chg[chgTop], cx=chg[chgTop+1], cy=chg[chgTop+2], delta=chg[chgTop+3];
			if( type>2 ) // entry for a 4 board (type = player+2)
			{
				fourboard(type-2)[cx][cy]-=delta;
				fourCount[type-2]-=delta;
				continue;
			}
			threatboard(type)[cx][cy]-=delta;
			if( type==1 ) threatValp1-=delta; else threatValp2-=delta;
		}
	}
	// gui version: same changes but handed back as a list so undo/redo can keep them per move
	private ArrayList<int[]> updateThreats(int x,int y,int player)
	{
		int mark=updateThreatsLog(x,y,player);
		ArrayList<int[]> changes=new ArrayList<int[]>((chgTop-mark)/4);
		for(int i=mark;i<chgTop;i+=4) changes.add(new int[] {chg[i],chg[i+1],chg[i+2],chg[i+3]});
		chgTop=mark; // the boards keep the changes, the list owns them now
		return changes;
	}
	private void undoThreats(ArrayList<int[]> changes)// helper func read changesList and update boards 
	{
		for(int i=changes.size()-1;i>=0;i--)
		{
			int[] c=changes.get(i);
			if( c[0]>2 ) // entry for a 4 board (first element = player+2)
			{
				fourboard(c[0]-2)[c[1]][c[2]]-=c[3];
				fourCount[c[0]-2]-=c[3];
				continue;
			}
			threatboard(c[0])[c[1]][c[2]]-=c[3];
			if( c[0]==1 ) threatValp1-=c[3]; else threatValp2-=c[3]; 
			// keep running total so dont have to sum the boards later save time
			// get the board of the player, go to correct x,y cell, 
			// minus off delta (we stored the num required to undo not the change itself)
		}
	}

	private int evalPos(int player)
	{
		int e=player==1?threatValp1-threatValp2:threatValp2-threatValp1;
		if( fourCount[1]+fourCount[2]==0 ) return e; // both patterns below need a 4 threat, most positions have none
		return e+patternScore(player)-patternScore(3-player);
	}
	// column patterns for player p, they only exist around 4 threat cells (T = threat cell of the owner):
	// 1) own 4 threat T with exactly two empty cells below it:
	//      T
	//      _
	//      _
	//      x
	//    one piece underneath turns it into a threat that needs the whole of the other player's turn to block (support + T), so if one more
	//    piece forces a block somewhere else the defender cant do both. worth a bonus to the owner.
	//    (if the empty cell right under T is an enemy 4 threat the support trick doesnt work, that case is pattern 2 and gets no bonus)
	// 2) my threat M directly above an enemy 4 threat E that has empty cells below it:
	//      M
	//      E
	//      _ (1 or more empties)
	//    whoever fills the lower cells loses the race for E (or both threats die and the enemy spent the moves over two turns while i spent a
	//    whole turn on one column), so M is worth less than the same threat with nothing under it. odd and even gaps work out the same way.
	//    M loses aboveEnemyFourPercent of its own value.
	private int patternScore(int p)
	{
		int[][] fbp=fourboard(p);
		int[][] fbe=fourboard(3-p);
		int[][] tbp=threatboard(p);
		int s=0;
		for(int c=0;c<n;c++)
			for(int r=top[c]-1;r>=0;r--) // empty cells that have at least one empty cell below them
			{
				if( fbp[r][c]!=0 && top[c]-r==2 && fbe[r+1][c]==0 ) s+=floatTwoFourBonus; // (not when the cell right under it is an enemy 4 threat: that is the pattern below)
				if( fbe[r][c]!=0 && r>0 && tbp[r-1][c]!=0 ) s-=tbp[r-1][c]*aboveEnemyFourPercent/100;
			}
		return s;
	}

	private int[] emptyCells=new int[5]; 
	// array of each cells position will be needed when grabbing wins 
	// cant store just 0/1 for each empty/filled cos we wont know where this window is after exiting the next func
	// will store each cell position as row*n + col so dont have to store two dimensional array (from claude)
	// doing emptyCells%n returns col and emptyCells//n returns row (neat)
	private int emptyCount=0;

	private int windowCost(int w,int player)// pieces needed to fill every empty cell of window w, 99 if blocked or more than 2 (cant block in one turn)
	{
		emptyCount=0;
		int cost=0;
		int maxdepth=0;
		int[] wr=wrow[w], wc=wcol[w];
		for(int k=0;k<5;k++)
		{
			int cx=wr[k];
			int cy=wc[k]; // sliding window 
			int v=boardstate[cx][cy];
			if( v==player ) continue;
			if( v!=0 ) return 99; // enemy piece in this window
			int depth=top[cy]-cx+1; // pieces needed to reach this cell (1 means this is landing cell etc.)
			// top stores the cell above the last piece in this col so need to +1...
			cost+=depth; // add the num to reach each and return 
			if( depth>maxdepth ) maxdepth=depth; // need this for vertical cols explained later
			emptyCells[emptyCount]=cx*n+cy; 
			emptyCount++;
		}
		if( wvert[w] ) cost=maxdepth; // vertical window, reaching the highest empty cell fills the ones under it, cost will double triple quadruple count 
		if( emptyCount==0 || cost>2 ) return 99;
		return cost;
	}
	// cols (first,second) needed to fill the empty cells of the window LAST PASSED to windowCost
	private int[] winPair()
	{
		int c1=emptyCells[0]%n;
		if( emptyCount==1 ) return new int[] {c1,c1}; 
		// if emptyCount=1 means winning move is in one col  (either win in c1 and ignore next OR go up then win with c1, c1) 
		// this assumes cost <=2 if cost == 3 then putting both here wont win cos cant reach 
		return new int[] {c1,emptyCells[1]%n}; 
		// if emptyCount==2, filling any two open cells in this window will win (again assume cost<=2)
		// cost cant be 1 if two empty cells and cost=2 means both are landable (not floating)
		// count>2 we wont call this func at all
	}


	// looks at every window that player can fill with 2 pieces and tries to find win OR windows that MUST be blocked for opponent (less work for alpha beta)
	// windows are found from the lowest two empty cells of each col (top[c] and top[c]-1), and only if that cell carries a threat for player (if not threat cant be instant win)
	// sets==null: returns the cols of the first such window (an instant win for player), null if there is none
	// sets!=null: adds the empty cells of every such window to sets (each one must be hit by the opponent as forced block), returns null

	private int[] scanWindows(int player,ArrayList<int[]> sets)
	{
		// sets decide whether we find wins or get opponents winning moves (forced blocks for me)
		// later we do findWins then ForcedBlocks for the player we are looking at
		//
		if( hot[player]==0 ) return null; // no window with 3+ of this player's pieces and no enemy piece: nothing can be filled with 2 pieces
		int[][] tb=threatboard(player);
		int[] mine=wcnt[player];
		int[] theirs=wcnt[3-player];
		for(int c=0;c<n;c++)
		{
			for(int r=top[c];r>=top[c]-1 && r>=0;r--)
			{
				if( tb[r][c]==0 ) continue; // no threat here means cant win from here (unless floating but thats taken care of when we loop to the floating threat)
				for(int w : cellWins[r*n+c]) //checking all windows thru this cell
				{
					if( mine[w]<3 || theirs[w]!=0 ) continue; // fewer than 3 of mine or an enemy piece: costs 3+ or blocked, windowCost would say >2 anyway
					if( windowCost(w,player)>2 ) continue; // cant win and gloal vars emptycells updated 
					if( sets==null ) return winPair(); // first mode return my wins
					int[] cells=java.util.Arrays.copyOf(emptyCells,emptyCount); //second mode check enemy wins
					boolean dup=false;
					for(int[] old : sets) if( java.util.Arrays.equals(old,cells) ) { dup=true; break; } // same threat window can be added twice so skip when adding smth thats alr there
					if( !dup ) sets.add(cells);
				}
			}
		}
		return null;
	}
	private boolean hitsAll(int a,int b,ArrayList<int[]> sets)// does playing cols (a,b) put a piece on at least one cell of every set
	{
		int cellA=top[a]*n+a; // store in same format as the list we have
		int cellB= (a==b)?(top[a]-1)*n+a:top[b]*n+b; // if same col...
		for(int[] set : sets)
		{
			boolean hit=false;
			for(int cell : set) if( cell==cellA || cell==cellB ) { hit=true; break; }
			if( !hit ) return false;
		}
		return true;
	}
	// builds the ordered (first,second) pairs for this node
	// forcedsets = the enemy windows this node must hit (forced block), already worked out once in eval, empty if there are none
	// instant wins are already taken care of in eval before this is called
	private boolean[] landScratch=new boolean[0],stackScratch=new boolean[0];
	private int[] landListScratch=new int[0];
	private void tryPair(int a,int b,ArrayList<int[]> forcedsets,ArrayList<int[]> hits)
	{
		if( top[b]<0 ) return;
		if( b==a && top[a]<1 ) return; // same col twice needs two free cells
		if( hitsAll(a,b,forcedsets) ) hits.add(allPairs.get(pairIndex(a,b))); // brute force search to find hitting pairs
		// then do alpha beta on all possible hitting pairs  
		// if only one move needed to block the other one still returns all possible values 
	}
	private int pairIndex(int a,int b) { return a*n-a*(a-1)/2+(b-a); } // position of pair (a,b), a<=b, in allPairs
	private boolean cantBlock=false; // set by genMoves: enemy threatens a win next turn and no pair of ours blocks every threat
	private ArrayList<int[]> genMoves(int player,ArrayList<int[]> forcedsets)
	{
		cantBlock=false;

		// see if enemy has instant win, return allHitting pair if any
		if( !forcedsets.isEmpty() )
		{
			ArrayList<int[]> hits=new ArrayList<int[]>();
			// a pair has to hit the FIRST set, and cellA is col a's landing cell, cellB is col b's landing cell (or the cell above it if b==a),
			// so only pairs that contain a landing cell of that set can hit everything. checking that first skips most hitsAll calls
			int[] first=forcedsets.get(0);
			boolean[] land=landScratch;  // col's landing cell is in the first set
			boolean[] stack=stackScratch; // the cell above the landing cell is in the first set (only a pair (c,c) fills it)
			java.util.Arrays.fill(land,false);
			java.util.Arrays.fill(stack,false);
			for(int cell : first)
			{
				int c=cell%n, r=cell/n;
				if( top[c]==r ) land[c]=true;
				else if( top[c]-1==r ) stack[c]=true;
			}
			int nl=0;
			int[] landList=landListScratch; // cols with a landing cell in the first set, ascending
			for(int c=0;c<n;c++) if( land[c] ) landList[nl++]=c;
			int li=0; // first entry of landList that is >a
			for(int a=0;a<n;a++)
			{
				while( li<nl && landList[li]<=a ) li++;
				if( top[a]<0 ) continue;
				// pairs (a,b), b ascending, that contain a landing cell of the first set: every b if a itself lands in it, else (a,a) if the cell
				// above a's landing cell is in it, then each b>a that lands in it. same pairs and same order as testing every (a,b)
				if( land[a] )
				{
					for(int b=a;b<n;b++) tryPair(a,b,forcedsets,hits);
				}
				else
				{
					if( stack[a] ) tryPair(a,a,forcedsets,hits);
					for(int i=li;i<nl;i++) tryPair(a,landList[i],forcedsets,hits);
				}
			}
			if( !hits.isEmpty() ) return hits;
			// if no hitting pair just return all so alpha beta can maximise level (delay loss)
			// (eval skips that search when there is at least one legal pair: see cantBlock)
			for(int a=0;a<n && !cantBlock;a++)
				for(int b=a;b<n;b++)
					if( top[a]>=0 && top[b]>=0 && !(b==a && top[a]<1) ) { cantBlock=true; break; }
		}

		// no forced moves, look at all possible unique pairs (one shared list, built once per board size, nobody changes it)
		return allPairs;
	}

	// ===================== transposition table =====================
	private static final int TT_SIZE=4194301; // prime just under 2^22 slots (about 96 MB per bot), slot = floorMod(hash1,TT_SIZE)
	private static final int TT_UPPER=0,TT_LOWER=1,TT_EXACT=2;
	private static final class TT
	{
		final long[] check=new long[TT_SIZE];	// hash2, confirms the slot holds this position
		final int[] alpha=new int[TT_SIZE];		// window the node was searched with, and the score it returned,
		final int[] beta=new int[TT_SIZE];		// all stored with the level effect removed (see removeLevel)
		final int[] value=new int[TT_SIZE];
		final byte[] rem=new byte[TT_SIZE];		// remaining depth the node was searched with, -1 = empty slot
		final byte[] bf=new byte[TT_SIZE];		// best NEXT pair from this position (not the move that led here)
		final byte[] bs=new byte[TT_SIZE];
		TT() { java.util.Arrays.fill(rem,(byte)-1); }
	}
	private void buildZobrist()
	{
		// fixed seeds so the keys are the same every run, two separate streams so hash1 and hash2 are independent
		java.util.SplittableRandom r1=new java.util.SplittableRandom(0x9E3779B97F4A7C15L);
		java.util.SplittableRandom r2=new java.util.SplittableRandom(0xC2B2AE3D27D4EB4FL);
		z1=new int[m][n][3];
		z2=new long[m][n][3];
		for(int r=0;r<m;r++)
			for(int c=0;c<n;c++)
				for(int p=1;p<=2;p++)
				{
					z1[r][c][p]=r1.nextInt();
					z2[r][c][p]=r2.nextLong();
				}
		zside1=r1.nextInt(); zside2=r2.nextLong();
		zqs1=r1.nextInt(); zqs2=r2.nextLong();
		if( m!=ttm || n!=ttn ) { tt1=null; tt2=null; tt=null; ttm=m; ttn=n; } // keys only mean something for this board size
		hash1=0;
		hash2=0;
	}
	// Every score carries a small level effect that pulls it towards 0: a good score is worth less the later it is reached, a bad one
	// hurts less the later it comes (so the bot takes wins/good positions sooner and delays losses). It is applied to the sign of the score,
	// not as a plain minus, because negating a score at every ply flips a plain minus into a plus and the bot would want good positions later.
	private static int applyLevel(int raw,int level)
	{
		return raw>level ? raw-level : raw<-level ? raw+level : 0;
	}
	// the table stores scores with the level effect taken off, so the same position found at another level just gets its own level applied again
	private static int removeLevel(int score,int level)
	{
		return score>0 ? score+level : score<0 ? score-level : 0;
	}
	private static int ttKind(int alpha,int beta,int value) // what the stored score is, relative to the window it was searched with
	{
		if( value<=alpha ) return TT_UPPER; // nothing beat alpha, real value is at most this
		if( value>=beta ) return TT_LOWER;	// cut off, real value is at least this
		return TT_EXACT;
	}
	// store this node, level effect taken off. same position already there: keep the deeper search, at equal depth keep the more informative one
	private void ttStore(int slot,long check,int remaining,int alpha,int beta,int value,int level,int bf,int bs)
	{
		alpha=removeLevel(alpha,level);
		beta=removeLevel(beta,level);
		value=removeLevel(value,level);
		if( tt.rem[slot]>=0 && tt.check[slot]==check )
		{
			if( tt.rem[slot]>remaining ) return;
			if( tt.rem[slot]==remaining )
			{
				int oldkind=ttKind(tt.alpha[slot],tt.beta[slot],tt.value[slot]);
				int newkind=ttKind(alpha,beta,value);
				if( oldkind==TT_EXACT && newkind!=TT_EXACT ) return;
				if( oldkind==newkind && oldkind==TT_LOWER && value<tt.value[slot] ) return; // keep the tighter bound
				if( oldkind==newkind && oldkind==TT_UPPER && value>tt.value[slot] ) return;
			}
		}
		tt.check[slot]=check;
		tt.alpha[slot]=alpha;
		tt.beta[slot]=beta;
		tt.value[slot]=value;
		tt.rem[slot]=(byte)remaining;
		tt.bf[slot]=(byte)bf;
		tt.bs[slot]=(byte)bs;
	}
	// stored best pair goes first, then the rest of its first-col group so the pairs sharing a first move stay next to each other
	private ArrayList<int[]> putHintFirst(ArrayList<int[]> pairs,int hf,int hs)
	{
		int at=-1;
		for(int i=0;i<pairs.size();i++)
		{
			int[] p=pairs.get(i);
			if( p[0]==hf && p[1]==hs ) { at=i; break; }
		}
		if( at<0 ) return pairs; // not one of the moves allowed here (collision), leave the order alone
		ArrayList<int[]> out=new ArrayList<int[]>(pairs.size());
		out.add(pairs.get(at));
		for(int[] p : pairs) if( p[0]==hf && p[1]!=hs ) out.add(p);
		for(int[] p : pairs) if( p[0]!=hf ) out.add(p);
		return out;
	}

	// ===================== move ordering =====================
	// ordering only changes how early alpha beta gets its cutoffs, not the score it returns
	private int[] midOrder;			// cols from the middle outwards, breaks ties
	private int[][][] pairTable;	// pairTable[a][b]={a,b}, read only
	private int[] colScores,colOrder,colRank; // scratch, only used inside colScoreOrder (no recursion in there)

	// how promising one piece of player in col c looks, read straight from the window counters (the piece is not actually placed)
	private int colScore(int c,int player)
	{
		int r=top[c];
		if( r<0 ) return -1; // full
		int s=0;
		int[] mine=wcnt[player];
		int[] theirs=wcnt[3-player];
		for(int w : cellWins[r*n+c])
		{
			int mc=mine[w], tc=theirs[w];
			if( tc==0 ) s+= mc>=3 ? 6 : mc==2 ? 8 : mc==1 ? 2 : 1; // guessed weights, tune if wanted
			else if( mc==0 && tc>=2 ) s+=4; // spoils an enemy window
		}
		return s;
	}
	// helper: returns the pairs with the best scoring cols first (colScore, ties middle outwards). pairs with the same first col stay next to each other
	private ArrayList<int[]> colScoreOrder(ArrayList<int[]> pairs,int player)
	{
		// insertion sort from the middle outwards, equal scores keep that order
		for(int i=0;i<n;i++)
		{
			int c=midOrder[i];
			int score=colScore(c,player);
			colScores[c]=score;
			int j=i;
			while( j>0 && colScores[colOrder[j-1]]<score ) { colOrder[j]=colOrder[j-1]; j--; }
			colOrder[j]=c;
		}
		ArrayList<int[]> out=new ArrayList<int[]>(pairs.size());
		if( pairs==allPairs ) // every pair: just walk the cols in sorted order
		{
			for(int i=0;i<n;i++)
				for(int j=i;j<n;j++) out.add(pairTable[colOrder[i]][colOrder[j]]);
		}
		else // forced blocks: same set of pairs, sorted by the rank of the first col then the second
		{
			for(int i=0;i<n;i++) colRank[colOrder[i]]=i;
			out.addAll(pairs);
			out.sort((x,y) -> x[0]!=y[0] ? colRank[x[0]]-colRank[y[0]] : colRank[x[1]]-colRank[y[1]]);
		}
		return out;
	}

	// helper: actually plays both pieces of every pair, scores the position with evalPos (best for the mover first).
	// stable sort so equal scores keep the order they came in. costs a put/updateThreats/evalPos/undo per pair
	private ArrayList<int[]> evalPosOrder(ArrayList<int[]> pairs,int player)
	{
		int sz=pairs.size();
		final int[] sc=new int[sz];
		int curfirst=-1,rowfirst=-1,markfirst=0;
		for(int i=0;i<sz;i++)
		{
			int[] pr=pairs.get(i);
			int a=pr[0], b=pr[1];
			sc[i]=Integer.MIN_VALUE;
			if( a!=curfirst ) // new first piece (pairs with the same first col are next to each other so it is only placed once)
			{
				if( rowfirst!=-1 ) { undoThreats(markfirst); unset(rowfirst,curfirst); rowfirst=-1; }
				curfirst=a;
				int r1=put(a,player);
				if( r1<0 ) continue; // full col
				rowfirst=r1>>1;
				if( (r1&1)==1 ) { unset(rowfirst,a); rowfirst=-1; continue; } // cant happen, eval takes instant wins first
				markfirst=updateThreatsLog(rowfirst,a,player);
			}
			if( rowfirst==-1 ) continue;
			int r2=put(b,player);
			if( r2<0 ) continue;
			int row2=r2>>1;
			if( (r2&1)==1 ) sc[i]=Integer.MAX_VALUE; // winning pair
			else
			{
				int mark2=updateThreatsLog(row2,b,player);
				sc[i]=evalPos(player);
				undoThreats(mark2);
			}
			unset(row2,b);
		}
		if( rowfirst!=-1 ) { undoThreats(markfirst); unset(rowfirst,curfirst); }
		Integer[] idx=new Integer[sz];
		for(int i=0;i<sz;i++) idx[i]=i;
		java.util.Arrays.sort(idx,(x,y)->Integer.compare(sc[y],sc[x]));
		ArrayList<int[]> out=new ArrayList<int[]>(sz);
		for(int i=0;i<sz;i++) out.add(pairs.get(idx[i]));
		return out;
	}

	// ---------------------------------------------------------------------------------------------------------
	// MOVE ORDERING SWITCH: eval calls orderMoves(pairs,player,depth). Exactly one version below is active.
	// To swap: comment out the active one and uncomment another, nothing else needs changing (same name and arguments).
	// depth is eval's depth after any forced extension, so botdepth-depth is the search budget left under this node.
	// All versions return the same score, they only differ in how soon alpha beta cuts. Measured (depth 8, hash off, 35 positions):
	// colScore 48s, pure evalPos 61s, mixed 29s. No ordering was about 4x slower than colScore on the 9 positions it finished.
	// ---------------------------------------------------------------------------------------------------------

	// VERSION 4 (ACTIVE): mixed colScore + evalPos. evalPos ordering while there is search left above the last turn,
	// colScore for the last turn (children are leaves) and for any extension past the horizon
	private ArrayList<int[]> orderMoves(ArrayList<int[]> pairs,int player,int depth)
	{
		pairs=colScoreOrder(pairs,player); // also decides ties for the evalPos sort
		if( depth+2<botdepth ) pairs=evalPosOrder(pairs,player);
		return pairs;
	}

	/* VERSION 1: no ordering (the original genMoves order: columns ascending, forced blocks ascending)
	private ArrayList<int[]> orderMoves(ArrayList<int[]> pairs,int player,int depth)
	{
		return pairs;
	}
	*/

	/* VERSION 2: pure colScore (middle outwards on ties)
	private ArrayList<int[]> orderMoves(ArrayList<int[]> pairs,int player,int depth)
	{
		return colScoreOrder(pairs,player);
	}
	*/

	/* VERSION 3: pure evalPos at every node (colScore decides ties)
	private ArrayList<int[]> orderMoves(ArrayList<int[]> pairs,int player,int depth)
	{
		return evalPosOrder(colScoreOrder(pairs,player),player);
	}
	*/

	// depth and level both count UP from 0 at the root, one turn (2 moves) = +2
	// level is the real num of recursion, depth is minused off when extension needed (stop recursion when depth reaches botdepth)
	private int eval(int depth, int level, int player, int lo, int hi)
	{	//if(level>=botdepth+maxQuiesenceExtension) return evalPos(player);
		if( stopsearch ) throw new SearchStopped(); // board is left half searched, init() rebuilds it
		boolean root=(level==0); // if first level of recursion then this is root
		int remaining=Math.min(botdepth-depth,127); // depth left as this node was entered (before a forced extension), what the table compares

		// instant win for me, if have just take no search needed
		int[] win=scanWindows(player,null); // call with null for mode one as mentioned
		if( win!=null )
		{
			if( root )
			{
				bestfirst=win[0];
				bestsecond=win[1];
			}
			return winscore-level; // minus level to make immediate wins matter more 
		}

		//instant wins for enemy is my forcedBlocks 
		ArrayList<int[]> forcedsets=new ArrayList<int[]>();
		scanWindows(3-player,forcedsets);
		boolean forced= !forcedsets.isEmpty();
		if( forced && useQuiescence ) depth-=1; // (quiescence switch) extend the search by 1 (by right shld be 2 but takes too long)
		// right now its basically extend search by one for every two forced blocks 
		// (kind of cos one move may be forced and other open but too complicated)
		// after hash table shld be able to use +=2 
		
		// stop at depth: quiet positions always, forced ones too if quiescence is off or the extension has reached its cap
		if( depth>=botdepth && (!forced || !useQuiescence || level>=botdepth+maxExtension) ) return applyLevel(evalPos(player),level); // if at bottom do evalPos
		// cos of the plus 2 stuff and the extension depth can jump past botdepth so check >= not ==

		// look this position up (only internal nodes, a leaf is cheaper to just evaluate)
		int slot=-1;
		long check=0;
		int hintFirst=-1,hintSecond=-1;
		if( tt!=null )
		{
			int h1=hash1^(player==2?zside1:0)^(useQuiescence?0:zqs1);
			check=hash2^(player==2?zside2:0)^(useQuiescence?0:zqs2);
			slot=Math.floorMod(h1,TT_SIZE); // mod (not %) so a negative hash1 still gives a valid slot
			if( tt.rem[slot]>=0 && tt.check[slot]==check ) // this position is stored here
			{
				hintFirst=tt.bf[slot]&0xFF; // its best next pair is tried first even when the stored score cant be used
				hintSecond=tt.bs[slot]&0xFF;
				if( !root && tt.rem[slot]>=remaining ) // searched at least as deep as we need (root always searches, it has to pick a move)
				{
					int a=tt.alpha[slot], b=tt.beta[slot], v=tt.value[slot];
					int kind=ttKind(a,b,v);
					int val=applyLevel(v,level);
					if( kind==TT_EXACT ) return val;
					if( useAlphaBeta ) // with alpha beta off only exact scores are any use
					{
						if( kind==TT_LOWER ) { if( val>lo ) lo=val; }
						else { if( val<hi ) hi=val; }
						if( lo>=hi ) return val; // window collapsed, no need to search
					}
				}
			}
		}

		int loOrig=lo; // the window we are about to search (after the table narrowed it), needed to tell what kind of score best is when we store it
		int best=Integer.MIN_VALUE;
		int bestPairFirst=-1,bestPairSecond=-1; // best pair to play FROM this position (what gets stored), not the move that led here
		ArrayList<int[]> pairs=genMoves(player,forcedsets);
 // forcedblocks handled inside 
		
		// enemy wins next turn whatever we play: every pair leaves one of its windows open, and our own instant win was ruled out above.
		// (a piece can only fill cells or make cells cheaper, never make an open window dearer) so every child would just return the enemy win
		if( cantBlock && !root ) return -(winscore-(level+2)); // root still searches so it has a move to play
		pairs=orderMoves(pairs,player,depth); // depth here is after any forced extension
		if( hintFirst>=0 ) pairs=putHintFirst(pairs,hintFirst,hintSecond); // the table's best pair still goes before everything
		// pairs with the same first item are next to each other so the first move is only set up once for all its seconds
		int curfirst=-1; // col of the first move currently on the board
		int rowfirst=-1; // row it landed in, -1 if nothing is on the board (col was full)
		int markfirst=0; // threat log position from before the first move's changes
		for(int[] pair : pairs)
		{
			int first=pair[0];
			int second=pair[1];
			if( first!=curfirst ) // new first move, take back the old one first
			{
				if( rowfirst!=-1 )
				{
					undoThreats(markfirst);
					unset(rowfirst,curfirst);
					rowfirst=-1;
				}
				curfirst=first;
				int resfirst=put(first,player);
				if( resfirst<0 ) continue;// this col was full dont need check the second move
				rowfirst=resfirst>>1;
				if( (resfirst&1)==1 ) // if this move wins just return it as best (shldnt happen since we alr win grab two moves ahead)
				{
					unset(rowfirst,first);
					if( root )
					{
						bestfirst=first;
						bestsecond=first;
					}
					return winscore-level;
				}
				markfirst=updateThreatsLog(rowfirst,first,player);
			}
			if( rowfirst==-1 ) continue; // first col was full

			int ressecond=put(second,player);
			if( ressecond<0 ) continue;
			int rowsecond=ressecond>>1;
			int value;
			if( (ressecond&1)==1 ) value=winscore-level; // minus level to prioritise faster win / slower loss 
			else // only check threats if not win 
			{
				int marksecond=updateThreatsLog(rowsecond,second,player);
				value=-eval(depth+2, level+2, 3-player, -hi, -lo);
				undoThreats(marksecond);
			}
			unset(rowsecond,second); 
			if( value>best )
			{
				best=value;
				bestPairFirst=first;
				bestPairSecond=second;
				if( root )
				{
					bestfirst=first;
					bestsecond=second;
				}
			}
			if( useAlphaBeta ) // with alpha beta off lo/hi never change so every node searches the full window and nothing is cut
			{
				if( best>lo ) lo=best;
				if( lo>=hi ) break; // rest of the sister nodes not gonna happen in a rational game 
			}
		}
		if( rowfirst!=-1 ) // take back the last first move 
		{
			undoThreats(markfirst);
			unset(rowfirst,curfirst);
		}

		if( best==Integer.MIN_VALUE ) return applyLevel(evalPos(player),level); // if no possible moves return score java -inf messes up when u try to times -1 
		if( tt!=null ) ttStore(slot,check,remaining,loOrig,hi,best,level,bestPairFirst,bestPairSecond); // hi, not the original: the window we actually searched
		return best;
	}
	// builds one bot's settings group in the control panel
	private void addBotOptions(JPanel panel,String name,JTextField depth,JTextField ext,JCheckBox ab,JCheckBox qs,JCheckBox hash)
	{
		panel.add(new JLabel(name+" depth:"));
		panel.add(depth);
		JLabel extlabel=new JLabel("max ext:");
		extlabel.setToolTipText("Most levels (pieces) forced blocks can extend the search past the depth. Only used when Quiescence is on. 0 = no extension past the depth");
		ext.setToolTipText(extlabel.getToolTipText());
		panel.add(extlabel);
		panel.add(ext);
		panel.add(ab);
		panel.add(qs);
		panel.add(hash);
		DefaultListener refocus=new DefaultListener()
		{
			public void actionPerformed(ActionEvent e)
			{
				game.requestFocus();	// only changes the setting, does not trigger a bot move
			}
		};
		ab.addActionListener(refocus);
		qs.addActionListener(refocus);
		hash.addActionListener(refocus);
	}
	// copies the settings of the bot about to move from the gui into the fields eval uses (called once per botmove)
	private void loadBotSettings(int player)
	{
		JTextField depthfield=player==1?depthp1:depthp2;
		int d=defaultbotdepth; // used if the box has something that is not a number
		try { d=Integer.parseInt(depthfield.getText().trim()); } catch(NumberFormatException e) { }
		if( d<1 ) d=1; // depth 0 would return at the root before a move is chosen
		depthfield.setText(""+d); // show the value actually used
		botdepth=d;
		int x=Integer.parseInt((player==1?extp1:extp2).getText()); // max extension, whole number >=0
		maxExtension=x;
		if( player==1 ) { if( lastext1!=x ) tt1=null; lastext1=x; } // results found under another cap must not be reused
		else { if( lastext2!=x ) tt2=null; lastext2=x; }
		useAlphaBeta=(player==1?abp1:abp2).isSelected();
		useQuiescence=(player==1?qsp1:qsp2).isSelected();
		useHash=(player==1?hashp1:hashp2).isSelected();
		if( useHash ) // each bot keeps its own table between its moves (made the first time it is needed)
		{
			if( player==1 ) { if( tt1==null ) tt1=new TT(); tt=tt1; }
			else { if( tt2==null ) tt2=new TT(); tt=tt2; }
		}
		else tt=null;
	}
	private boolean botChecked(int player) // which player selected to be bot 
	{
		return player==1?botp1.isSelected():botp2.isSelected();
	}
	private void maybeBotMove() 
	{
		if( replaying==false && botChecked(currentplayer) ) botmove();
	}
	private void botmove() // starts the search and returns straight away, the moves are placed in done()
	{
		if( botworker!=null || gameover || movesThisTurn!=0 ) return;
		final int player=currentplayer;
		loadBotSettings(player); // read this bot's gui settings once (on the UI thread), eval only uses the fields
		bestfirst=-1;
		bestsecond=-1;
		stopsearch=false;
		final java.util.concurrent.CountDownLatch finished=new java.util.concurrent.CountDownLatch(1);
		botfinished=finished;

		botworker=new SwingWorker<Integer,Void>()
		{
			public Integer doInBackground() // background thread, no gui calls in here
			{
				try
				{
					// both level and depth start off at 0 and count up
					// level will alw plus 2 per turn to keep track of top level
					// depth will plus 2 per turn, minus 1 when a forced block extends it (return evalPos at depth>=botdepth and stop extending, later can change to continue extending)
					return eval(0, 0, player, -winscore-100, winscore+100);
				}
				finally { finished.countDown(); }
			}
			public void done() // back on the UI thread
			{
				if( botworker!=this ) return; // this search was stopped by a new game / load
				botworker=null; // clear before placing, so place() can start the next bot
				int value;
				try { value=get(); }
				catch(Exception e) { e.printStackTrace(); return; } // without get() errors in the search vanish silently
				if( bestfirst==-1 ) {
					System.out.println("no best found");
					return;
				}
				System.out.println(turncount + ": player "+player+" bot plays cols "+bestfirst+","+bestsecond+" score "+value+" (depth "+botdepth+", alpha-beta "+(useAlphaBeta?"on":"off")+", quiescence "+(useQuiescence?"on":"off")+", hash "+(useHash?"on":"off")+")");
				int second=bestsecond;
				place(bestfirst,player);
				place(second,player); // may start the other bot
			}
		};
		botworker.execute();
	}
	// stops a running search and waits for its thread to let go of the board (takes almost no time)
	private void stopBot()
	{
		if( botworker==null ) return;
		stopsearch=true;
		try { botfinished.await(); }
		catch(InterruptedException e) { Thread.currentThread().interrupt(); }
		botworker=null;
	}

	private JComponent makepiece(int player)
	{
		if( player==1 )
		{
			JLabel heart=new JLabel("<html><div style='font-size: 42; color: #f0f;'>❤</div></html>");
			heart.setBorder(BorderFactory.createEmptyBorder(-7,-1,0,-1));
			return heart;
		}
		if( teddyicon!=null ) return new JLabel(teddyicon);
		JLabel teddy=new JLabel("🧸",SwingConstants.CENTER);
		teddy.setFont(new Font("Segoe UI Emoji",Font.PLAIN,35));
		teddy.setBorder(BorderFactory.createEmptyBorder(7,0,0,0));
		teddy.setForeground(new Color(0,204,0));
		return teddy;
	}
	
	public static void main(String[] args)
	{
		SwingUtilities.invokeLater( new Runnable() { public void run() { new Connect5(); } } );
	}
}