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

	private final int weightGrounded=1; // changeable weights
	private final int weightOneBelow=2;
	private final int weightTwoBelow=3;

	private final int[] threatBase={0,0,0,1000,4000,4000};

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
	private final int botdepth=6;
	// private final int maxQuiesenceExtension = 30; // dont want quiesence search to extend too much
	// usually get infinte recursion if dont cap quiesence cos both can keep making threats (infinite until all possible moves are exhausted )

	// when doing weighted scores can increase this 
	private final int winscore=100000000;
	// maybe make it scale with boardsize cos my threat - oppthreat scales with it so migh overtake at large boards
	private int bestfirst=-1;
	private int bestsecond=-1;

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
							if( key.equals("10") ) init();	// initalizes on Enter within (control)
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
		// Get board size //
		try
		{
			m=Integer.parseInt(inputm.getText());
			n=Integer.parseInt(inputn.getText());
		} catch(NumberFormatException e) { }
		boardstate=new int[m][n];
		top=new int[n];
		java.util.Arrays.fill(top,m-1);// every col starts empty so the next piece lands on the bottom row
		threat1=new int[m][n];
		threat2=new int[m][n];
		four1=new int[m][n];
		four2=new int[m][n];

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
							place(y, currentplayer);// just give me column is enough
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
				 
			}
		}.execute();
	}

    private int currentPointer()
	{
		return (turncount-1)*2+movesThisTurn;
	} // dont have to keep doing logic with pointer just +- turns and moves for undo redo then this will update 
	

	private int[] set(int col, int player)
	{
		int row=top[col];
		if( row<0 ) return new int[] {-1,0};// col full
		boardstate[row][col]=player;
		top[col]--;
		// do the wholee gravity thing in set then return which row it ended up in for place to do gui
		return new int[] {row, checkwin(row,col)}; // return checkwin from set just process it outside whenever we call set
	}
	
// note that machine undo does not need all the turn logic since we are handling turns by hardcoding nested loops into the recursion so all that excess logic is unnecessaryy 
	private void unset(int row, int col){//used by machine
		boardstate[row][col] = 0;
		top[col] = row;// the removed piece was the top of its stack, so its row is the landing row again
	}
	//
	private void undo()// these are not used by our machine they are just for gui
	{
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

	private int countdir(int x,int y,int dx,int dy,int player) // dont add count <5 check makes it slower
	// count<5 will never trigger cos if count >=5 the previous move wouldve alr won so we just adding 
	// and if empty we cut off anyway so we never check more than 5 cells already
	{
		int count=0;
		x+=dx; // dont count original just hardcode add 1 in checkwin 
		y+=dy; // will double count the current cell if we add here 
		// cos outside we call this func to piece count = count to the left + count to the right (+1)
		while( x>=0 && x<m && y>=0 && y<n && boardstate[x][y]==player ) // once opponent piece seen exit cos no need continue counting
		{
			count++;
			x+=dx; // move in x and y axis based on directions passed in 
			y+=dy;
		}
		return count;
	}
	private int checkwin(int x,int y)
	{
		int player=boardstate[x][y]; // already set to be the player that made the move
		int[][] dirs={{1,0},{0,1},{1,1},{1,-1}}; //  four upper directins take negative for opp direction makes 8
		for(int[] d : dirs)
		{
            int dx = d[0];
            int dy = d[1];
			int count=1+countdir(x,y,dx,dy,player)+countdir(x,y,-dx,-dy,player); //add 1 outside countdir to prevent double count
			if(count>=5) return 1;
		}
		return 0;
	}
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
	private boolean windowHasFour(int[][] fb,int sx,int sy,int dx,int dy)// true if any empty cell in this window is a 4 threat cell for the owner of fourBoard (fb)
	{
		for(int k=0;k<5;k++)
		{
			int cx=sx+k*dx;
			int cy=sy+k*dy;
			if( boardstate[cx][cy]==0 && fb[cx][cy]!=0 ) return true;
		}
		return false;
	}


// last time used isThreat since each cell stores weight and thats it now we store product of base and weight 
// 
	private int threatValue(int x,int y,int player)
	{
		if( boardstate[x][y]!=0 ) return 0;
		int[][] dirs={{1,0},{0,1},{1,1},{1,-1}};
		int bestbase=0; // explained later
		int[][] fb=fourboard(player);
		for(int[] d : dirs)
		{
			int dx=d[0];
			int dy=d[1];
			for(int start=-4;start<=0;start++)
			{
				int sx=x+start*dx;
				int sy=y+start*dy;
				int ex=sx+4*dx; // get start and eend for each window and loop thru all windows 
				int ey=sy+4*dy; // like sliding the window across 
				if( sx<0 || sx>=m || sy<0 || sy>=n || ex<0 || ex>=m || ey<0 || ey>=n ) continue;
				int mine=0;
				boolean blocked=false;
				for(int k=0;k<5;k++) // then inside a window loop to check 
				{
					int v=boardstate[sx+k*dx][sy+k*dy];
					if( v==player ) mine++;
					else if( v!=0 )
					{
						blocked=true; // one enemy piece blocks whole window just go next
						break;
					}
				}
				//                   only if current base found is better than prev windows 
				if( !blocked && mine>=3 && threatBase[mine]>bestbase && !(mine==3 && windowHasFour(fb,sx,sy,dx,dy)) ) {// only return the longest base 
					// cell can be a threat with 3 or 4 nearby, we only return the biggest one 
					// being a threat for two windows in one cell is not that good cos they block both with one peice 
					// so dont return sum just max
					// also if this is a 3 threat window but has 4 threat somewhere else its "useless" (see explanation in windowHasFour())
					bestbase=threatBase[mine];
				}
					
			}
		}
		return bestbase*threatWeight(x,y);
	}

	// always try not hardcode +-1 cos later on i want to add weights to the threats 
	private ArrayList<int[]> updateThreats(int x,int y,int player)
	// update threats around the recently placed cell 
	{
		ArrayList<int[]> changes=new ArrayList<int[]>();
		// first index denotes: 1=p1 threatboard change, 2=... 3=p1 fourboard change, 4=...
		for(int p=1;p<=2;p++)
		{
			int[][] tb=threatboard(p); // remove this cell from threat
			if( tb[x][y]!=0 )
			{
				changes.add(new int[] {p,x,y,-tb[x][y]});
				if( p==1 ) threatValp1-=tb[x][y]; else threatValp2-=tb[x][y];
				tb[x][y]=0;
			}
			int[][] fbp=fourboard(p); // the placed cell is no longer an empty 4 threat cell
			if( fbp[x][y]!=0 )
			{
				changes.add(new int[] {p+2,x,y,-fbp[x][y]}); // type p+2 = entry for the 4 board of player p
				fbp[x][y]=0;
			}
		}
		int[][] tb=threatboard(player);
		int[][] fb=fourboard(player);
		int[][] dirs={{1,0},{0,1},{1,1},{1,-1}};
		boolean saw3=false;// set in pass 0 if a 3 window shows up, pass 1 is only needed then
		// need two separate passes cos all 4s need to be placed before we decide whether this 3 will be useful or not
		for(int pass=0;pass<2;pass++) // pass 0 writes the 4 threats first, pass 1 does the 3 windows so it can see those 4 threats on the board
		{
		if( pass==1 && !saw3 ) break;
		for(int[] d : dirs)
		{
			int dx=d[0];
			int dy=d[1];
			int start=-4; // sliding window from -4 to 0 implement left to right thinking directions loop will take care of rest
			while( start<=0 )
			{
				int sx=x+start*dx; // start of window
				int sy=y+start*dy;
				int ex=sx+4*dx; //end of window
				int ey=sy+4*dy;
				if( sx<0 || sx>=m || sy<0 || sy>=n || ex<0 || ex>=m || ey<0 || ey>=n )
				{
					start++;
					continue;
				}
				int mine=0;
				int blocked=-1;
				for(int k=0;k<5;k++)
				{
					int v=boardstate[sx+k*dx][sy+k*dy];
					if( v==player ) mine++;
					else if( v!=0 )
					{
						blocked=k; // store index of blocked instead of true false so we can jump over that cell 
						break;
					}
				}
				if( blocked>=0 )
				{
					start+=blocked+1;
					continue;
				}
				if( pass==0 && mine==3 ) saw3=true;
				// ignore 3 threats that are 4 threats again see WindowhasFour explanation
				if( pass==0 ? mine>=4 : ( mine==3 && !windowHasFour(fb,sx,sy,dx,dy) ) )// ignore 4s on pass 1
				{
					for(int k=0;k<5;k++) // look thru window and make all empty cells threats 
					{
						int cx=sx+k*dx;
						int cy=sy+k*dy;
						if( boardstate[cx][cy]==0 )
						{
							if( mine>=4 && fb[cx][cy]==0 ) // the one empty cell of a 4 window is a real 4 threat
							{
								changes.add(new int[] {player+2,cx,cy,1});
								fb[cx][cy]=1;
							}
							int w=threatBase[mine]*threatWeight(cx,cy);
							if( w>tb[cx][cy] )
							{
								int delta=w-tb[cx][cy]; // add the change 
								// so later undo can come back to this threat level 
								// if store final value dk what original value was
								changes.add(new int[] {player,cx,cy,delta});
								if( player==1 ) threatValp1+=delta; else threatValp2+=delta;
								tb[cx][cy]=w;
							}
						}
					}
				}
				start++;
			}
		}
		}
		int enemy=3-player;
		int[][] eb=threatboard(enemy);
		for(int[] d : dirs) // now do the same thing to remove threats from the other board that got blocked
		// but first need to check which cells in all 4 directions WERE a threat and now are not (might still be threat cos of another direction passing thru that cell)
		{
			int dx=d[0];
			int dy=d[1];
			int start=-4;
			while( start<=0 )
			{
				int sx=x+start*dx;
				int sy=y+start*dy;
				int ex=sx+4*dx; // loop thru windows 
				int ey=sy+4*dy;
				if( sx<0 || sx>=m || sy<0 || sy>=n || ex<0 || ex>=m || ey<0 || ey>=n )
				{
					start++;
					continue;
				}
				int theirs=0;
				int blocked=-1;
				for(int k=0;k<5;k++) // in each window 
				{
					int cx=sx+k*dx; // loop thru all cells in this window 
					int cy=sy+k*dy;
					int v=boardstate[cx][cy]; // get whether this is my piece 
					if( v==enemy ) theirs++;
					else if( v==player && (cx!=x || cy!=y) )
					{
						blocked=k; // same logic as above 
						break;
					}
				}
				if( blocked>=0 )
				{
					start+=blocked+1;
					continue;
				}
				if( theirs>=3 )
				{
					for(int k=0;k<5;k++)
					{
						int cx=sx+k*dx;
						int cy=sy+k*dy;
						if( boardstate[cx][cy]==0 && eb[cx][cy]!=0 ) // cells that were enemy threats and still empty (so might be mine AND enemy now)
						{
							int nv=threatValue(cx,cy,enemy);
							if( nv!=eb[cx][cy] ) 
							// if new < old (cant be more since i cant ADD value to enemy threat) 
							// future may add heuristic that increases enemy value temporarily so shld check != instead of <
							// BUT we are checking enemyThreat!=0 2 lines above so heuristic that makes enemy treat go from 0 to + will still be ignored just take note 
							{
								int delta=nv-eb[cx][cy];// same thing as mine add the difference 
								changes.add(new int[] {enemy,cx,cy,delta});
								if( enemy==1 ) threatValp1+=delta; else threatValp2+=delta;
								eb[cx][cy]=nv;
							}
						}
					}
				}
				start++;
			}
		}
		for(int r=x-1;r>=x-2 && r>=0;r--) // when placing a piece threats above it might get demoted 
		{// only look 2 cells up cos 3 and above all same weightage wont change 
			for(int p=1;p<=2;p++)
			{
				int[][] pb=threatboard(p);
				if( pb[r][y]==0 ) continue;
//				int w=threatWeight(r,y);
				int w=threatValue(r,y,p);
				int delta=w-pb[r][y]; // calc change in threat level and add that to changes so it rolls back same logic cant js store enew value 
				if( delta==0 ) continue;
				changes.add(new int[] {p,r,y,delta}); // 
				if( p==1 ) threatValp1+=delta; else threatValp2+=delta;
				pb[r][y]=w;
			}
		}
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
		return player==1?threatValp1-threatValp2:threatValp2-threatValp1;
	}


	private int[] emptyCells=new int[5]; 
	// array of each cells position will be needed when grabbing wins 
	// cant store just 0/1 for each empty/filled cos we wont know where this window is after exiting the next func
	// will store each cell position as row*n + col so dont have to store two dimensional array (from claude)
	// doing emptyCells%n returns col and emptyCells//n returns row (neat)
	private int emptyCount=0;
	private int windowCost(int sx,int sy,int dx,int dy,int player)// pieces needed to fill every empty cell of this window, 99 if blocked or more than 2 (cant block in one turn)
	{
		emptyCount=0;
		int cost=0;
		int maxdepth=0;
		for(int k=0;k<5;k++)
		{
			int cx=sx+k*dx;
			int cy=sy+k*dy; // sliding window 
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
		if( dy==0 ) cost=maxdepth; // dy=0 is vertical window, reaching the highest empty cell fills the ones under it, cost will double triple quadruple count 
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
		int[][] tb=threatboard(player);
		int[][] dirs={{1,0},{0,1},{1,1},{1,-1}};
		for(int c=0;c<n;c++)
		{
			for(int r=top[c];r>=top[c]-1 && r>=0;r--)
			{
				if( tb[r][c]==0 ) continue; // no threat here means cant win from here (unless floating but thats taken care of when we loop to the floating threat)
				for(int[] d : dirs)
				{
					int dx=d[0];
					int dy=d[1];
					for(int start=-4;start<=0;start++) //checking all windows thru this cell
					{
						int sx=r+start*dx;
						int sy=c+start*dy;
						int ex=sx+4*dx; 
						int ey=sy+4*dy;
						if( sx<0 || sx>=m || sy<0 || sy>=n || ex<0 || ex>=m || ey<0 || ey>=n ) continue;// cant win
						if( windowCost(sx,sy,dx,dy,player)>2 ) continue; // cant win and gloal vars emptycells updated 
						if( sets==null ) return winPair(); // first mode return my wins
						int[] cells=java.util.Arrays.copyOf(emptyCells,emptyCount); //second mode check enemy wins
						boolean dup=false;
						for(int[] old : sets) if( java.util.Arrays.equals(old,cells) ) { dup=true; break; } // same threat window can be added twice so skip when adding smth thats alr there
						if( !dup ) sets.add(cells);
					}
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
	private ArrayList<int[]> genMoves(int player,ArrayList<int[]> forcedsets)
	{
		ArrayList<int[]> pairs=new ArrayList<int[]>();

		// see if enemy has instant win, return allHitting pair if any
		if( !forcedsets.isEmpty() )
		{
			ArrayList<int[]> hits=new ArrayList<int[]>();
			for(int a=0;a<n;a++)
			{
				if( top[a]<0 ) continue;
				for(int b=a;b<n;b++)
				{
					if( top[b]<0 ) continue;
					if( b==a && top[a]<1 ) continue; // same col twice needs two free cells
					if( hitsAll(a,b,forcedsets) ) hits.add(new int[] {a,b}); // brute force search to find hitting pairs
					// then do alpha beta on all possible hitting pairs  
					// if only one move needed to block the other one still returns all possible values 
				}
			}
			if( !hits.isEmpty() ) return hits;
			// if no hitting pair just return all so alpha beta can maximise level (delay loss)
		}

		// no forced moves, look at all possible unique pairs 
		for(int first=0;first<n;first++)
			for(int second=first;second<n;second++) pairs.add(new int[] {first,second});
		return pairs;
	}

	// depth and level both count UP from 0 at the root, one turn (2 moves) = +2
	// level is the real num of recursion, depth is minused off when extension needed (stop recursion when depth reaches botdepth)
	private int eval(int depth, int level, int player, int lo, int hi)
	{	//if(level>=botdepth+maxQuiesenceExtension) return evalPos(player);
		boolean root=(level==0); // if first level of recursion then this is root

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
		if( forced ) depth-=1; // extend the search by 1 (by right shld be 2 but takes too long)
		// right now its basically extend search by one for every two forced blocks 
		// (kind of cos one move may be forced and other open but too complicated)
		// after hash table shld be able to use +=2 
		
		// if( !forced && depth>=botdepth ) return evalPos(player);
		// for now dont extend if leaf is forcedblock (takes too long)
		// for best result use !forced && depth>=botdepth 
		if( !forced && depth>=botdepth ) return evalPos(player); // if at bottom do evalPos 
		// cos of the plus 2 stuff and the extension depth can jump past botdepth so check >= not ==

		int best=Integer.MIN_VALUE;
		ArrayList<int[]> pairs=genMoves(player,forcedsets); // forcedblocks handled inside 
		// pairs with the same first item are next to each other so the first move is only set up once for all its seconds
		int curfirst=-1; // col of the first move currently on the board
		int rowfirst=-1; // row it landed in, -1 if nothing is on the board (col was full)
		ArrayList<int[]> changesfirst=null;
		for(int[] pair : pairs)
		{
			int first=pair[0];
			int second=pair[1];
			if( first!=curfirst ) // new first move, take back the old one first
			{
				if( rowfirst!=-1 )
				{
					undoThreats(changesfirst);
					unset(rowfirst,curfirst);
					rowfirst=-1;
				}
				curfirst=first;
				int[] resfirst=set(first,player);
				rowfirst=resfirst[0];
				if( rowfirst==-1 ) continue;// this col was full dont need check the second move
				if( resfirst[1]==1 ) // if this move wins just return it as best (shldnt happen since we alr win grab two moves ahead)
				{
					unset(rowfirst,first);
					if( root )
					{
						bestfirst=first;
						bestsecond=first;
					}
					return winscore-level;
				}
				changesfirst=updateThreats(rowfirst,first,player);
			}
			if( rowfirst==-1 ) continue; // first col was full

			int[] ressecond=set(second,player);
			int rowsecond=ressecond[0];
			if( rowsecond==-1 ) continue;
			int value;
			if( ressecond[1]==1 ) value=winscore-level; // minus level to prioritise faster win / slower loss 
			else // only check threats if not win 
			{
				ArrayList<int[]> changessecond=updateThreats(rowsecond,second,player);
				value=-eval(depth+2, level+2, 3-player, -hi, -lo);
				undoThreats(changessecond);
			}
			unset(rowsecond,second); 
			if( value>best )
			{
				best=value;
				if( root )
				{
					bestfirst=first;
					bestsecond=second;
				}
			}
			if( best>lo ) lo=best;
			if( lo>=hi ) break; // rest of the sister nodes not gonna happen in a rational game 
		}
		if( rowfirst!=-1 ) // take back the last first move 
		{
			undoThreats(changesfirst);
			unset(rowfirst,curfirst);
		}

		if( best==Integer.MIN_VALUE ) return evalPos(player); // if no possible moves return score java -inf messes up when u try to times -1 
		return best;
	}
	private boolean botChecked(int player) // which player selected to be bot 
	{
		return player==1?botp1.isSelected():botp2.isSelected();
	}
	private void maybeBotMove() 
	{
		if( replaying==false && botChecked(currentplayer) ) botmove();
	}
	private void botmove()
	{
		if( gameover || movesThisTurn!=0 ) return;
		int player=currentplayer;
		bestfirst=-1;
		bestsecond=-1;

		int value=eval(0, 0, player, -winscore-100, winscore+100);// both level and depth start off at 0 and count up
		// level will alw plus 2 per turn to keep track of top level
		// depth will plus 2 per turn, minus 1 when a forced block extends it (return evalPos at depth>=botdepth and stop extending, later can change to continue extending)
		if( bestfirst==-1 ) {
			System.out.println("no best found");
			return;
		}
		System.out.println(turncount + ": player "+player+" bot plays cols "+bestfirst+","+bestsecond+" score "+value);
		place(bestfirst,player);
		place(bestsecond,player);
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
