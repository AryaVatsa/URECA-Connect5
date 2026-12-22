package test;
// Connect5 constant tuner, TWO PHASES, no gui, no printing inside the bot, many games at once on many threads.
//
//  Phase A (depth DEPTH_A=6, small hash tables, fast): genetic algorithm over ALL tunable constants from scratch.
//  Phase B (depth DEPTH_B=8, big hash tables, slow): starts from the best of phase A, searches only a box around it, and decides by itself how long to run:
//      the depth 6 winner plays along as the "anchor". after every generation the best challengers play it. if after MIN_GENS_B generations nobody
//      beats the anchor by SIGNIFICANT_EDGE it stops early (depth 6 constants are fine at depth 8). if somebody does, it keeps going (up to MAX_GENS_B)
//      until the edge stops growing for PATIENCE_B generations.
//  Both phases end with a round robin of the best candidates against each other, against the original constants and (phase B) the depth 6 winner.
//
// Genes (every scoring constant of Connect5.java). A cell's threat value = threatBase[count] * weight(empty cells below it), plus 3 extra terms:
//   0 threatBase[4]            (threatBase[5] is set equal)      3 wastePerPiece           reward for making the enemy waste pieces blocking
//   1 weightOneBelow                                             4 floatTwoFourBonus       4 threat with exactly two empty cells under it
//   2 weightTwoBelow                                             5 aboveEnemyFourPercent   % lost by a threat sitting right above an enemy 4 threat
// Fixed reference scale: threatBase[3]=1000 and weightGrounded=4. The extra terms are absolute numbers, so they only make sense TOGETHER with this scale:
// paste ALL the printed constants (including weightGrounded=4 and threatBase[3]=1000), do not mix them with your old ones.
// Your current Connect5.java (weights 1/2/3, base 1000/4000, waste 100, float 3000, 25%) is the same bot as 4/8/12, 4000, 400, 12000, 25 on this scale.
//
// Fitness = weighted win rate against the other members of the population. Every match = 2 games from the empty board + 2 games from the same random
// opening, colours swapped each time (first-move advantage and opening luck cancel). EMPTY_SHARE of the weight is on the empty-board games.
// Bots are deterministic so an empty-board game between two sets of constants is played once and remembered. Runs are reproducible (MASTER_SEED).
//
// Usage: java -Xmx5g test.Connect5Tuner       (full run)     java test.Connect5Tuner quick  (tiny smoke test, a few minutes)
//        java test.Connect5Tuner bench        (times one game at each depth)
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorCompletionService;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicLong;

public final class Connect5Tuner
{
	// ============================ SETTINGS (edit these) ============================
	static final int M=10, N=15;				// board size, same as the gui default
	static long MASTER_SEED=20240607L;			// same seed = same openings/pairings/mutations
	static int OPENING_TURNS=2;					// random turns (2 moves each) before the bots take over in the random-opening games
	static double EMPTY_SHARE=0.7;				// fraction of every win rate that comes from the empty-board games (the rest: random openings)
	static int THREADS_WANTED=Runtime.getRuntime().availableProcessors();	// games at the same time (auto reduced per phase if the heap is too small)
	static int TOURNEY_K=3;						// parent selection: best of K random members
	static double MUTATION_P=0.9;				// chance a child is mutated at all

	// ---- phase A: depth 6, from scratch over the whole range ----
	static int DEPTH_A=6;
	static int TT_A=1048573;					// slots per bot table (23 bytes each: ~24 MB per bot)
	static int POP_A=32, GENS_A=24, ROUNDS_A=6;	// population, generations, matches each member plays per generation (1 match = 4 games)
	static int ELITES_A=3, IMMIGRANTS_A=3;		// best members kept unchanged / brand new random members per generation
	static double MUT_START_A=1.0, MUT_END_A=0.35;	// mutation step size, shrinks over the generations
	static int FINALISTS_A=10, FINAL_MATCHES_A=8;	// round robin: best N by lifetime win rate (+ the reference sets), matches per pair (2 empty-board games per pair on top)
	static int SEEDS_FOR_B=6;					// best N of the phase A round robin seed phase B (and define its search box)

	// ---- phase B: depth 8, bigger tables, adaptive length ----
	static int DEPTH_B=8;
	static int TT_B=4194301;					// ~96 MB per bot, same as your game. with 16 threads: 16*(2*96+48) MB = ~3.9 GB heap needed -> use -Xmx5g
	static int POP_B=16, ROUNDS_B=3;
	static int ELITES_B=2, IMMIGRANTS_B=1;
	static double MUT_START_B=0.7, MUT_END_B=0.3;
	static int MIN_GENS_B=3;					// always run at least this many generations before deciding to stop
	static int MAX_GENS_B=10;					// never more than this
	static double SIGNIFICANT_EDGE=0.58;		// the best challenger must beat the depth 6 winner (at depth 8) by this weighted score to count as a real improvement
	static int PATIENCE_B=3;					// after that: stop once the edge has not grown for this many generations
	static int CHALLENGERS=3, ANCHOR_MATCHES=3;	// each generation the top CHALLENGERS play ANCHOR_MATCHES matches (2 empty-board + 2 random games in the first) vs the anchor
	static int FINALISTS_B=6, FINAL_MATCHES_B=4;

	// ============================ genes ============================
	static final int GENES=6;
	static final String[] GENE_NAMES={"threatBase[4]","weightOneBelow","weightTwoBelow","wastePerPiece","floatTwoFourBonus","aboveEnemyFourPercent"};
	static final int B3=1000;					// threatBase[3], fixed reference
	static final int WG=4;						// weightGrounded, fixed reference
	static final int[] BASE={4000,8,12,400,12000,25};			// your current Connect5.java on this scale
	static final int[] OLD6_OFF={7250,19,10,0,0,0};				// winner of the earlier depth 6 run (before the 3 extra terms existed): extra terms switched off
	static final int[][] SEEDS_A={BASE,{4000,8,12,0,0,0},{7250,19,10,400,12000,25},OLD6_OFF,{6500,18,14,400,12000,25},{4750,14,14,400,12000,25},{11000,21,8,400,12000,25}};

	static final class Space	// allowed range of every gene
	{
		final int[] min,max,step;
		final boolean[] log;	// gene is mutated multiplicatively
		Space(int[] min,int[] max,int[] step,boolean[] log) { this.min=min; this.max=max; this.step=step; this.log=log; }
		static Space global()
		{
			return new Space(new int[] {1000,4,4,0,0,0},new int[] {24000,24,36,2000,40000,80},new int[] {250,1,1,50,500,5},new boolean[] {true,false,false,false,false,false});
		}
		int snap(int gene,double v)
		{
			long k=Math.round((v-min[gene])/(double)step[gene]);
			long val=min[gene]+k*step[gene];
			return (int)Math.max(min[gene],Math.min(max[gene],val));
		}
		Cand make(double[] raw)
		{
			int[] g=new int[GENES];
			for(int i=0;i<GENES;i++) g[i]=snap(i,raw[i]);
			return new Cand(g);
		}
		double fromUnit(int gene,double u)
		{
			if( log[gene] ) return Math.exp(Math.log(min[gene])+u*(Math.log(max[gene])-Math.log(min[gene])));
			return min[gene]+u*(max[gene]-min[gene]);
		}
		Cand random(Random r)
		{
			double[] raw=new double[GENES];
			for(int i=0;i<GENES;i++) raw[i]=fromUnit(i,r.nextDouble());
			return make(raw);
		}
		Cand crossover(Cand a,Cand b,Random r)	// each gene: from a, from b, or the blend of both
		{
			double[] raw=new double[GENES];
			for(int i=0;i<GENES;i++)
			{
				double u=r.nextDouble();
				if( u<0.35 ) raw[i]=a.g[i];
				else if( u<0.70 ) raw[i]=b.g[i];
				else raw[i]=log[i] ? Math.sqrt((double)a.g[i]*b.g[i]) : (a.g[i]+b.g[i])/2.0;
			}
			return make(raw);
		}
		Cand mutate(Cand c,double scale,Random r)	// every gene changes with probability 0.4, at least one always does
		{
			for(int t=0;t<10;t++)
			{
				double[] raw=new double[GENES];
				for(int i=0;i<GENES;i++)
				{
					raw[i]=c.g[i];
					if( r.nextDouble()<0.4 )
					{
						if( log[i] ) raw[i]=c.g[i]*Math.exp(r.nextGaussian()*0.4*scale);
						else raw[i]=c.g[i]+r.nextGaussian()*0.12*(max[i]-min[i])*scale;
					}
				}
				Cand m=make(raw);
				if( !m.key().equals(c.key()) ) return m;
			}
			for(int t=0;t<10;t++)	// tiny search box: just nudge one gene by a step or two
			{
				double[] raw=new double[GENES];
				for(int i=0;i<GENES;i++) raw[i]=c.g[i];
				int i=r.nextInt(GENES);
				raw[i]+=(r.nextBoolean()?1:-1)*step[i]*(1+r.nextInt(2));
				Cand m=make(raw);
				if( !m.key().equals(c.key()) ) return m;
			}
			return random(r);
		}
		// box around some candidates, widened by frac of their spread (at least minSteps steps), kept inside this space
		Space around(List<Cand> cs,double frac,int minSteps)
		{
			int[] lo=new int[GENES],hi=new int[GENES];
			for(int i=0;i<GENES;i++)
			{
				int a=Integer.MAX_VALUE,b=Integer.MIN_VALUE;
				for(Cand c : cs) { a=Math.min(a,c.g[i]); b=Math.max(b,c.g[i]); }
				double pad=Math.max(frac*(b-a),minSteps*step[i]);
				lo[i]=snap(i,a-pad); hi[i]=snap(i,b+pad);
			}
			return new Space(lo,hi,step,log);
		}
		String describe()
		{
			StringBuilder sb=new StringBuilder();
			for(int i=0;i<GENES;i++) sb.append("  "+GENE_NAMES[i]+" "+min[i]+".."+max[i]+"\n");
			return sb.toString();
		}
	}

	// ============================ candidate = one set of constants ============================
	static final class Stat
	{
		int w,d,l;				// raw counts
		double pts,wt,wt2;		// weighted points, sum of weights, sum of squared weights (empty-board games weigh more)
		int games() { return w+d+l; }
		double rate() { return wt==0 ? 0 : pts/wt; }
		double neff() { return wt2==0 ? 0 : wt*wt/wt2; }	// effective number of games, for the error bars
		void reset() { w=d=l=0; pts=wt=wt2=0; }
	}
	static final class Cand
	{
		final int[] g;					// the genes
		final Stat cur=new Stat();		// this generation / this round robin
		final Stat life=new Stat();		// every game this exact set ever played (in the fitness matches)
		final Stat vsA=new Stat();		// phase B: games against the anchor
		Cand(int[] g) { this.g=g.clone(); }
		String key() { return g[0]+"/"+g[1]+"/"+g[2]+"/"+g[3]+"/"+g[4]+"/"+g[5]; }
		boolean isBase() { return Arrays.equals(g,BASE); }
		String desc() { return String.format("b4=%5d w=%d/%2d/%2d waste=%4d fl2=%5d pct=%2d",g[0],WG,g[1],g[2],g[3],g[4],g[5]); }
	}
	static Cand getOrMake(Map<String,Cand> all,int[] g)
	{
		Cand c=new Cand(g);
		Cand ex=all.get(c.key());
		if( ex!=null ) return ex;
		all.put(c.key(),c);
		return c;
	}
	static final class Match
	{
		final int a,b; final long seed; final double ew;	// ew = weight of each of the 2 empty-board games (0 = no empty-board games in this match)
		Match(int a,int b,long seed,double ew) { this.a=a; this.b=b; this.seed=seed; this.ew=ew; }
	}
	static double emptyWeight(int randomMatches) // weight per empty-board game so that EMPTY_SHARE of the total weight is on them (random games weigh 1 each)
	{
		return EMPTY_SHARE/(1-EMPTY_SHARE)*randomMatches;
	}
	static final class H2H	// head to head matrices of one tournament, weighted
	{
		final double[][] pts,wt,wt2;
		H2H(int n) { pts=new double[n][n]; wt=new double[n][n]; wt2=new double[n][n]; }
	}

	// ============================ engine (the bot, copied from Connect5.java without gui and without prints) ============================
	// One Engine = one bot with its own board copy, threat boards, window counters, zobrist hash and transposition table.
	// Both engines of a game are told every move, so each keeps its threat boards built with ITS OWN constants (that is why there are two).
	private static final int[][] DIRS={{1,0},{0,1},{1,1},{1,-1}};
	private static final int TT_UPPER=0,TT_LOWER=1,TT_EXACT=2;
	private static final class TT
	{
		final long[] check;
		final int[] alpha,beta,value;
		final byte[] rem,bf,bs;		// rem = remaining depth, -1 = empty slot
		TT(int size)
		{
			check=new long[size]; alpha=new int[size]; beta=new int[size]; value=new int[size];
			rem=new byte[size]; bf=new byte[size]; bs=new byte[size];
			Arrays.fill(rem,(byte)-1);
		}
		void clear() { Arrays.fill(rem,(byte)-1); }
	}
	private static final class Engine
	{
		final int m,n;
		final int botdepth;
		final int ttSize;
		final int winscore=100000000;
		// constants being tested (set by configure)
		int weightGrounded,weightOneBelow,weightTwoBelow;
		int[] threatBase=new int[] {0,0,0,1000,4000,4000};
		// the three extra scoring terms (see patternScore / wasteReward)
		int wastePerPiece,floatTwoFourBonus,aboveEnemyFourPercent;
		final int[] fourCount=new int[3];		// fourCount[p]: number of cells on p's four board
		// board
		final int[][] boardstate;
		final int[] top;
		final int[][] threat1,threat2,four1,four2;
		int threatValp1=0,threatValp2=0;
		int bestfirst=-1,bestsecond=-1;
		// windows
		int nw;
		int[][] wrow,wcol;
		boolean[] wvert;
		int[][] cellWins;
		int[][] wcnt;
		int[] hot=new int[3];
		ArrayList<int[]> allPairs=new ArrayList<int[]>();
		boolean[] landScratch,stackScratch;
		int[] landListScratch;
		// zobrist + table
		final int[][][] z1;
		final long[][][] z2;
		int zside1;
		long zside2;
		int hash1=0;
		long hash2=0;
		final TT tt;
		// threat change log
		final int[] threeWins=new int[32];
		int[] chg=new int[1<<16];
		int chgTop=0;
		int[] emptyCells=new int[5];
		int emptyCount=0;
		boolean cantBlock=false;

		Engine(int m,int n,int depth,int ttSize)
		{
			this.m=m; this.n=n;
			this.botdepth=depth; this.ttSize=ttSize;
			tt=new TT(ttSize);
			boardstate=new int[m][n];
			top=new int[n];
			threat1=new int[m][n]; threat2=new int[m][n]; four1=new int[m][n]; four2=new int[m][n];
			// same fixed seeds as Connect5.java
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
			buildWindows();
			newGame();
		}
		void configure(Cand c)
		{
			weightGrounded=WG; weightOneBelow=c.g[1]; weightTwoBelow=c.g[2];
			threatBase=new int[] {0,0,0,B3,c.g[0],c.g[0]};
			wastePerPiece=c.g[3]; floatTwoFourBonus=c.g[4]; aboveEnemyFourPercent=c.g[5];
		}
		void newGame()
		{
			for(int r=0;r<m;r++)
			{
				Arrays.fill(boardstate[r],0);
				Arrays.fill(threat1[r],0); Arrays.fill(threat2[r],0);
				Arrays.fill(four1[r],0); Arrays.fill(four2[r],0);
			}
			Arrays.fill(top,m-1);
			Arrays.fill(wcnt[1],0); Arrays.fill(wcnt[2],0);
			hot[1]=0; hot[2]=0;
			threatValp1=0; threatValp2=0;
			Arrays.fill(fourCount,0);
			hash1=0; hash2=0;
			chgTop=0;
			tt.clear();	// table entries depend on the constants, never carry them into another game
		}
		// play a move for real (no search). returns -1 col full, else (row<<1)|win
		int apply(int col,int player)
		{
			int r=put(col,player);
			if( r<0 || (r&1)==1 ) return r;
			int mark=updateThreatsLog(r>>1,col,player);
			chgTop=mark;	// keep the changes on the threat boards
			return r;
		}
		int[] search(int player)
		{
			bestfirst=-1; bestsecond=-1;
			eval(0,0,player,-winscore-100,winscore+100);
			return new int[] {bestfirst,bestsecond};
		}

		void buildWindows()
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
		}
		int put(int col,int player)
		{
			int row=top[col];
			if( row<0 ) return -1;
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
				if( c==5 ) win=1;
				if( theirs[w]==0 ) { if( c==3 ) hot[player]++; }
				else if( c==1 && theirs[w]>=3 ) hot[3-player]--;
			}
			return (row<<1)|win;
		}
		void unset(int row,int col)
		{
			int p=boardstate[row][col];
			hash1^=z1[row][col][p];
			hash2^=z2[row][col][p];
			boardstate[row][col]=0;
			top[col]=row;
			int[] mine=wcnt[p];
			int[] theirs=wcnt[3-p];
			for(int w : cellWins[row*n+col])
			{
				int c=mine[w]--;
				if( theirs[w]==0 ) { if( c==3 ) hot[p]--; }
				else if( c==1 && theirs[w]>=3 ) hot[3-p]++;
			}
		}
		int[][] threatboard(int player) { return player==1?threat1:threat2; }
		int[][] fourboard(int player) { return player==1?four1:four2; }
		int threatWeight(int row,int col)
		{
			int empty=top[col]-row;
			if( empty==0 ) return weightGrounded;
			if( empty==1 ) return weightOneBelow;
			return weightTwoBelow;
		}
		boolean windowHasFour(int[][] fb,int w)
		{
			int[] wr=wrow[w], wc=wcol[w];
			for(int k=0;k<5;k++)
				if( boardstate[wr[k]][wc[k]]==0 && fb[wr[k]][wc[k]]!=0 ) return true;
			return false;
		}
		int threatValue(int x,int y,int player)
		{
			if( boardstate[x][y]!=0 ) return 0;
			int bestbase=0;
			int[][] fb=fourboard(player);
			int[] mine=wcnt[player];
			int[] theirs=wcnt[3-player];
			for(int w : cellWins[x*n+y])
			{
				int c=mine[w];
				if( c<3 || theirs[w]!=0 ) continue;
				if( threatBase[c]>bestbase && !(c==3 && windowHasFour(fb,w)) ) bestbase=threatBase[c];
			}
			return bestbase*threatWeight(x,y);
		}
		void logChange(int type,int x,int y,int delta)
		{
			if( chgTop+4>chg.length ) chg=Arrays.copyOf(chg,chg.length*2);
			if( type>2 ) fourCount[type-2]+=delta;
			chg[chgTop++]=type;
			chg[chgTop++]=x;
			chg[chgTop++]=y;
			chg[chgTop++]=delta;
		}
		int updateThreatsLog(int x,int y,int player)
		{
			int mark=chgTop;
			for(int p=1;p<=2;p++)
			{
				int[][] tb=threatboard(p);
				if( tb[x][y]!=0 )
				{
					logChange(p,x,y,-tb[x][y]);
					if( p==1 ) threatValp1-=tb[x][y]; else threatValp2-=tb[x][y];
					tb[x][y]=0;
				}
				int[][] fbp=fourboard(p);
				if( fbp[x][y]!=0 )
				{
					logChange(p+2,x,y,-fbp[x][y]);
					fbp[x][y]=0;
				}
			}
			int[][] tb=threatboard(player);
			int[][] fb=fourboard(player);
			int[] cw=cellWins[x*n+y];
			int[] mine=wcnt[player];
			int[] theirs=wcnt[3-player];
			int enemy=3-player;
			int[][] eb=threatboard(enemy);
			int[] threes=threeWins;
			int nthree=0;
			for(int w : cw)
			{
				int t=theirs[w];
				int cnt=mine[w];
				if( t==0 )
				{
					if( cnt==3 ) { threes[nthree++]=w; continue; }
					if( cnt<4 ) continue;
					for(int k=0;k<5;k++)
					{
						int cx=wrow[w][k];
						int cy=wcol[w][k];
						if( boardstate[cx][cy]==0 )
						{
							if( fb[cx][cy]==0 )
							{
								logChange(player+2,cx,cy,1);
								fb[cx][cy]=1;
							}
							int wt=threatBase[cnt]*threatWeight(cx,cy);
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
				else if( t>=3 && cnt==1 )
				{
					for(int k=0;k<5;k++)
					{
						int cx=wrow[w][k];
						int cy=wcol[w][k];
						if( boardstate[cx][cy]==0 && eb[cx][cy]!=0 )
						{
							int nv=threatValue(cx,cy,enemy);
							if( nv!=eb[cx][cy] )
							{
								int delta=nv-eb[cx][cy];
								logChange(enemy,cx,cy,delta);
								if( enemy==1 ) threatValp1+=delta; else threatValp2+=delta;
								eb[cx][cy]=nv;
							}
						}
					}
				}
			}
			for(int i=0;i<nthree;i++)
			{
				int w=threes[i];
				if( windowHasFour(fb,w) ) continue;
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
			for(int r=x-1;r>=x-2 && r>=0;r--)
			{
				for(int p=1;p<=2;p++)
				{
					int[][] pb=threatboard(p);
					if( pb[r][y]==0 ) continue;
					int wt=threatValue(r,y,p);
					int delta=wt-pb[r][y];
					if( delta==0 ) continue;
					logChange(p,r,y,delta);
					if( p==1 ) threatValp1+=delta; else threatValp2+=delta;
					pb[r][y]=wt;
				}
			}
			return mark;
		}
		void undoThreats(int mark)
		{
			while( chgTop>mark )
			{
				chgTop-=4;
				int type=chg[chgTop], cx=chg[chgTop+1], cy=chg[chgTop+2], delta=chg[chgTop+3];
				if( type>2 )
				{
					fourboard(type-2)[cx][cy]-=delta;
					fourCount[type-2]-=delta;
					continue;
				}
				threatboard(type)[cx][cy]-=delta;
				if( type==1 ) threatValp1-=delta; else threatValp2-=delta;
			}
		}
		int evalPos(int player)
		{
			int e=player==1?threatValp1-threatValp2:threatValp2-threatValp1;
			if( fourCount[1]+fourCount[2]==0 ) return e;	// both patterns below need a 4 threat
			return e+patternScore(player)-patternScore(3-player);
		}
		// column patterns around 4 threat cells: (1) own 4 threat with exactly two empty cells below it gets floatTwoFourBonus,
		// (2) own threat directly above an enemy 4 threat (with empties below it) loses aboveEnemyFourPercent % of its value
		int patternScore(int p)
		{
			int[][] fbp=fourboard(p);
			int[][] fbe=fourboard(3-p);
			int[][] tbp=threatboard(p);
			int s=0;
			for(int c=0;c<n;c++)
				for(int r=top[c]-1;r>=0;r--)
				{
					if( fbp[r][c]!=0 && top[c]-r==2 && fbe[r+1][c]==0 ) s+=floatTwoFourBonus;
					if( fbe[r][c]!=0 && r>0 && tbp[r-1][c]!=0 ) s-=tbp[r-1][c]*aboveEnemyFourPercent/100;
				}
			return s;
		}
		// small reward for the side that makes the other side waste moves blocking
		int wasteReward(ArrayList<int[]> forcedsets)
		{
			if( forcedsets.isEmpty() ) return 0;
			for(int cell : forcedsets.get(0))
			{
				if( top[cell%n]!=cell/n ) continue;
				boolean inAll=true;
				for(int i=1;i<forcedsets.size() && inAll;i++)
				{
					boolean in=false;
					for(int x : forcedsets.get(i)) if( x==cell ) { in=true; break; }
					inAll=in;
				}
				if( inAll ) return wastePerPiece;
			}
			return 2*wastePerPiece;
		}
		int windowCost(int w,int player)
		{
			emptyCount=0;
			int cost=0;
			int maxdepth=0;
			int[] wr=wrow[w], wc=wcol[w];
			for(int k=0;k<5;k++)
			{
				int cx=wr[k];
				int cy=wc[k];
				int v=boardstate[cx][cy];
				if( v==player ) continue;
				if( v!=0 ) return 99;
				int depth=top[cy]-cx+1;
				cost+=depth;
				if( depth>maxdepth ) maxdepth=depth;
				emptyCells[emptyCount]=cx*n+cy;
				emptyCount++;
			}
			if( wvert[w] ) cost=maxdepth;
			if( emptyCount==0 || cost>2 ) return 99;
			return cost;
		}
		int[] winPair()
		{
			int c1=emptyCells[0]%n;
			if( emptyCount==1 ) return new int[] {c1,c1};
			return new int[] {c1,emptyCells[1]%n};
		}
		int[] scanWindows(int player,ArrayList<int[]> sets)
		{
			if( hot[player]==0 ) return null;
			int[][] tb=threatboard(player);
			int[] mine=wcnt[player];
			int[] theirs=wcnt[3-player];
			for(int c=0;c<n;c++)
			{
				for(int r=top[c];r>=top[c]-1 && r>=0;r--)
				{
					if( tb[r][c]==0 ) continue;
					for(int w : cellWins[r*n+c])
					{
						if( mine[w]<3 || theirs[w]!=0 ) continue;
						if( windowCost(w,player)>2 ) continue;
						if( sets==null ) return winPair();
						int[] cells=Arrays.copyOf(emptyCells,emptyCount);
						boolean dup=false;
						for(int[] old : sets) if( Arrays.equals(old,cells) ) { dup=true; break; }
						if( !dup ) sets.add(cells);
					}
				}
			}
			return null;
		}
		boolean hitsAll(int a,int b,ArrayList<int[]> sets)
		{
			int cellA=top[a]*n+a;
			int cellB=(a==b)?(top[a]-1)*n+a:top[b]*n+b;
			for(int[] set : sets)
			{
				boolean hit=false;
				for(int cell : set) if( cell==cellA || cell==cellB ) { hit=true; break; }
				if( !hit ) return false;
			}
			return true;
		}
		void tryPair(int a,int b,ArrayList<int[]> forcedsets,ArrayList<int[]> hits)
		{
			if( top[b]<0 ) return;
			if( b==a && top[a]<1 ) return;
			if( hitsAll(a,b,forcedsets) ) hits.add(allPairs.get(pairIndex(a,b)));
		}
		int pairIndex(int a,int b) { return a*n-a*(a-1)/2+(b-a); }
		ArrayList<int[]> genMoves(int player,ArrayList<int[]> forcedsets)
		{
			cantBlock=false;
			if( !forcedsets.isEmpty() )
			{
				ArrayList<int[]> hits=new ArrayList<int[]>();
				int[] first=forcedsets.get(0);
				boolean[] land=landScratch;
				boolean[] stack=stackScratch;
				Arrays.fill(land,false);
				Arrays.fill(stack,false);
				for(int cell : first)
				{
					int c=cell%n, r=cell/n;
					if( top[c]==r ) land[c]=true;
					else if( top[c]-1==r ) stack[c]=true;
				}
				int nl=0;
				int[] landList=landListScratch;
				for(int c=0;c<n;c++) if( land[c] ) landList[nl++]=c;
				int li=0;
				for(int a=0;a<n;a++)
				{
					while( li<nl && landList[li]<=a ) li++;
					if( top[a]<0 ) continue;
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
				for(int a=0;a<n && !cantBlock;a++)
					for(int b=a;b<n;b++)
						if( top[a]>=0 && top[b]>=0 && !(b==a && top[a]<1) ) { cantBlock=true; break; }
			}
			return allPairs;
		}

		// ---- transposition table ----
		int applyLevel(int raw,int level)
		{
			return raw>level ? raw-level : raw<-level ? raw+level : 0;
		}
		int removeLevel(int score,int level)
		{
			return score>0 ? score+level : score<0 ? score-level : 0;
		}
		int ttKind(int alpha,int beta,int value)
		{
			if( value<=alpha ) return TT_UPPER;
			if( value>=beta ) return TT_LOWER;
			return TT_EXACT;
		}
		void ttStore(int slot,long check,int remaining,int alpha,int beta,int value,int level,int bf,int bs)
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
					if( oldkind==newkind && oldkind==TT_LOWER && value<tt.value[slot] ) return;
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
		ArrayList<int[]> putHintFirst(ArrayList<int[]> pairs,int hf,int hs)
		{
			int at=-1;
			for(int i=0;i<pairs.size();i++)
			{
				int[] p=pairs.get(i);
				if( p[0]==hf && p[1]==hs ) { at=i; break; }
			}
			if( at<0 ) return pairs;
			ArrayList<int[]> out=new ArrayList<int[]>(pairs.size());
			out.add(pairs.get(at));
			for(int[] p : pairs) if( p[0]==hf && p[1]!=hs ) out.add(p);
			for(int[] p : pairs) if( p[0]!=hf ) out.add(p);
			return out;
		}

		// ---- the search: alpha-beta on, quiescence on, hash table on (always), same as the new Connect5.java ----
		int eval(int depth,int level,int player,int lo,int hi)
		{
			boolean root=(level==0);
			int remaining=Math.min(botdepth-depth,127);

			int[] win=scanWindows(player,null);
			if( win!=null )
			{
				if( root )
				{
					bestfirst=win[0];
					bestsecond=win[1];
				}
				return winscore-level;
			}

			ArrayList<int[]> forcedsets=new ArrayList<int[]>();
			scanWindows(3-player,forcedsets);
			boolean forced=!forcedsets.isEmpty();
			if( forced ) depth-=1;
			if( depth>=botdepth ) return applyLevel(evalPos(player)-wasteReward(forcedsets),level);

			int loOrig=lo;
			int hintFirst=-1,hintSecond=-1;
			int h1=hash1^(player==2?zside1:0);
			long check=hash2^(player==2?zside2:0);
			int slot=Math.floorMod(h1,ttSize);
			if( tt.rem[slot]>=0 && tt.check[slot]==check )
			{
				hintFirst=tt.bf[slot]&0xFF;
				hintSecond=tt.bs[slot]&0xFF;
				if( !root && tt.rem[slot]>=remaining )
				{
					int a=tt.alpha[slot], b=tt.beta[slot], v=tt.value[slot];
					int kind=ttKind(a,b,v);
					int val=applyLevel(v,level);
					if( kind==TT_EXACT ) return val;
					if( kind==TT_LOWER ) { if( val>lo ) lo=val; }
					else { if( val<hi ) hi=val; }
					if( lo>=hi ) return val;
				}
			}

			int best=Integer.MIN_VALUE;
			int bestPairFirst=-1,bestPairSecond=-1;
			ArrayList<int[]> pairs=genMoves(player,forcedsets);
			if( cantBlock && !root ) return -(winscore-(level+2));
			if( hintFirst>=0 ) pairs=putHintFirst(pairs,hintFirst,hintSecond);
			int curfirst=-1;
			int rowfirst=-1;
			int markfirst=0;
			for(int[] pair : pairs)
			{
				int first=pair[0];
				int second=pair[1];
				if( first!=curfirst )
				{
					if( rowfirst!=-1 )
					{
						undoThreats(markfirst);
						unset(rowfirst,curfirst);
						rowfirst=-1;
					}
					curfirst=first;
					int resfirst=put(first,player);
					if( resfirst<0 ) continue;
					rowfirst=resfirst>>1;
					if( (resfirst&1)==1 )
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
				if( rowfirst==-1 ) continue;

				int ressecond=put(second,player);
				if( ressecond<0 ) continue;
				int rowsecond=ressecond>>1;
				int value;
				if( (ressecond&1)==1 ) value=winscore-level;
				else
				{
					int marksecond=updateThreatsLog(rowsecond,second,player);
					value=-eval(depth+2,level+2,3-player,-hi,-lo);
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
				if( best>lo ) lo=best;
				if( lo>=hi ) break;
			}
			if( rowfirst!=-1 )
			{
				undoThreats(markfirst);
				unset(rowfirst,curfirst);
			}
			if( best==Integer.MIN_VALUE ) return applyLevel(evalPos(player)-wasteReward(forcedsets),level);
			ttStore(slot,check,remaining,loOrig,hi,best,level,bestPairFirst,bestPairSecond);
			return best;
		}
	}

	// ============================ one game ============================
	// both engines see every move. p1Idx = which engine plays player 1. returns 1 = player 1 won, 2 = player 2 won, 0 = draw
	static final AtomicLong GAMES_P1=new AtomicLong(),GAMES_P2=new AtomicLong(),GAMES_DRAW=new AtomicLong();
	static int playGame(Engine[] eng,int p1Idx,long openingSeed,int openingTurns)
	{
		int result=playGameInner(eng,p1Idx,openingSeed,openingTurns);
		if( result==1 ) GAMES_P1.incrementAndGet(); else if( result==2 ) GAMES_P2.incrementAndGet(); else GAMES_DRAW.incrementAndGet();
		return result;
	}
	static int playGameInner(Engine[] eng,int p1Idx,long openingSeed,int openingTurns)
	{
		eng[0].newGame();
		eng[1].newGame();
		Random rnd=new Random(openingSeed);
		int placed=0;
		for(int k=0;k<openingTurns*2;k++) // random opening, the same one is used for both colour assignments
		{
			int player=((k/2)%2==0)?1:2;
			int col;
			do { col=rnd.nextInt(N); } while( eng[0].top[col]<0 );
			int r0=eng[0].apply(col,player);
			if( r0!=eng[1].apply(col,player) ) throw new IllegalStateException("engines out of sync");
			placed++;
			if( (r0&1)==1 ) return player;
		}
		int turn=openingTurns;
		while( true )
		{
			if( placed>=M*N ) return 0;
			int player=(turn%2==0)?1:2;
			Engine mover=eng[player==1?p1Idx:1-p1Idx];
			int[] pr=mover.search(player);
			for(int k=0;k<2;k++)
			{
				int col=pr[k];
				if( col<0 || col>=N || mover.top[col]<0 ) // should not happen, just keep the game going
				{
					col=-1;
					for(int c=0;c<N;c++) if( mover.top[c]>=0 ) { col=c; break; }
					if( col<0 ) return 0;
				}
				int r0=eng[0].apply(col,player);
				if( r0!=eng[1].apply(col,player) || eng[0].hash1!=eng[1].hash1 ) throw new IllegalStateException("engines out of sync");
				placed++;
				if( (r0&1)==1 ) return player;
				if( placed>=M*N ) return 0;
			}
			turn++;
		}
	}

	// ============================ one phase = one depth + table size + thread pool ============================
	static final long START=System.nanoTime();
	static String clock(long nanos)
	{
		long s=nanos/1000000000L;
		return String.format("%d:%02d:%02d",s/3600,(s/60)%60,s%60);
	}
	static final class Phase
	{
		final String name;
		final int depth,ttSize,threads;
		final ExecutorService ex;
		final ThreadLocal<Engine[]> engines;	// two engines per thread (one per bot), made on first use
		// empty-board games are deterministic: "p1constants>p2constants" -> result (1 player 1 won, 2 player 2 won, 0 draw)
		final ConcurrentHashMap<String,Integer> emptyCache=new ConcurrentHashMap<String,Integer>();
		long gamesPlayed=0;
		Phase(String name,final int depth,final int ttSize)
		{
			this.name=name; this.depth=depth; this.ttSize=ttSize;
			long perThread=2L*ttSize*23+48L*1024*1024;
			int byMemory=(int)Math.max(1,(long)(Runtime.getRuntime().maxMemory()*0.85)/perThread);
			threads=Math.max(1,Math.min(THREADS_WANTED,byMemory));
			ex=Executors.newFixedThreadPool(threads,new java.util.concurrent.ThreadFactory()
			{
				public Thread newThread(Runnable r) { Thread t=new Thread(r); t.setDaemon(true); return t; }
			});
			engines=new ThreadLocal<Engine[]>()
			{
				protected Engine[] initialValue() { return new Engine[] {new Engine(M,N,depth,ttSize),new Engine(M,N,depth,ttSize)}; }
			};
			System.out.println("\n######## "+name+": depth "+depth+", quiescence on, alpha-beta on, hash on ("+ttSize+" slots per bot) ########");
			System.out.println("threads "+threads+" (cpus "+THREADS_WANTED+", heap "+Runtime.getRuntime().maxMemory()/(1024*1024)+" MB, "+perThread/(1024*1024)+" MB per thread)");
			if( threads<THREADS_WANTED ) System.out.println("  fewer threads than cpus because of memory: use -Xmx"+((long)(THREADS_WANTED*perThread/0.85*1.1/(1024*1024)))+"m or more, or lower the table size");
		}
		void close() { ex.shutdownNow(); }
	}

	static int emptyBoardGame(Phase ph,Engine[] e,Cand p1,Cand p2)
	{
		String key=p1.key()+">"+p2.key();
		Integer cached=ph.emptyCache.get(key);
		if( cached!=null ) return cached;
		e[0].configure(p1);
		e[1].configure(p2);
		int r=playGame(e,0,0L,0);
		ph.emptyCache.put(key,r);
		return r;
	}
	static void addTo(Stat s,int result,double weight) // result from the owner's view: 1 win, 0 draw, -1 loss
	{
		if( result>0 ) s.w++; else if( result<0 ) s.l++; else s.d++;
		s.pts+=weight*(result+1)/2.0; s.wt+=weight; s.wt2+=weight*weight;
	}
	// a match = up to 4 games between A and B: from the EMPTY board (A is player 1, then B is player 1; weight ew each, skipped when ew=0)
	// and from a random opening (A is player 1, then B is player 1; weight 1 each).
	// challenge=true: the results only go into A's vsA stats (phase B: challenger A against the anchor B)
	static final class Result { int a,b; int[] g=new int[4]; double ew; }
	static void playMatches(final Phase ph,String label,List<Cand> list,List<Match> matches,H2H h,boolean challenge) throws Exception
	{
		ExecutorCompletionService<Result> cs=new ExecutorCompletionService<Result>(ph.ex);
		for(final Match mt : matches)
		{
			final Cand A=list.get(mt.a), B=list.get(mt.b);
			cs.submit(new Callable<Result>()
			{
				public Result call()
				{
					Engine[] e=ph.engines.get();
					Result r=new Result();
					r.a=mt.a; r.b=mt.b; r.ew=mt.ew;
					if( mt.ew>0 )
					{
						r.g[0]=emptyBoardGame(ph,e,A,B);	// A is player 1
						r.g[1]=emptyBoardGame(ph,e,B,A);	// B is player 1
					}
					e[0].configure(A);
					e[1].configure(B);
					r.g[2]=playGame(e,0,mt.seed,OPENING_TURNS);	// A is player 1
					r.g[3]=playGame(e,1,mt.seed,OPENING_TURNS);	// B is player 1
					return r;
				}
			});
		}
		long t0=System.nanoTime(), lastPrint=t0;
		for(int done=1;done<=matches.size();done++)
		{
			Result r=cs.take().get();
			Cand a=list.get(r.a), b=list.get(r.b);
			// result from a's view: 1 a won, -1 b won, 0 draw. games 0 and 2 have a as player 1, games 1 and 3 have b as player 1
			int[] ra={r.g[0]==1?1:r.g[0]==2?-1:0, r.g[1]==2?1:r.g[1]==1?-1:0, r.g[2]==1?1:r.g[2]==2?-1:0, r.g[3]==2?1:r.g[3]==1?-1:0};
			double[] wts={r.ew,r.ew,1,1};
			double sa=0,tw=0,tw2=0;
			for(int k=0;k<4;k++)
			{
				if( wts[k]==0 ) continue;
				if( challenge ) addTo(a.vsA,ra[k],wts[k]);
				else { addTo(a.cur,ra[k],wts[k]); addTo(a.life,ra[k],wts[k]); addTo(b.cur,-ra[k],wts[k]); addTo(b.life,-ra[k],wts[k]); }
				sa+=wts[k]*(ra[k]+1)/2.0; tw+=wts[k]; tw2+=wts[k]*wts[k];
			}
			h.pts[r.a][r.b]+=sa; h.pts[r.b][r.a]+=tw-sa;
			h.wt[r.a][r.b]+=tw; h.wt[r.b][r.a]+=tw;
			h.wt2[r.a][r.b]+=tw2; h.wt2[r.b][r.a]+=tw2;
			ph.gamesPlayed+=(r.ew>0?4:2);
			long now=System.nanoTime();
			if( now-lastPrint>30000000000L || done==matches.size() )
			{
				lastPrint=now;
				long el=now-t0;
				long eta=(long)(el/(double)done*(matches.size()-done));
				System.out.println("  ["+label+"] "+done+"/"+matches.size()+" matches ("+(done*100/matches.size())+"%)  eta of this step "+clock(eta)+"  total time "+clock(now-START)+"  games counted "+ph.gamesPlayed+" (distinct empty-board games played: "+ph.emptyCache.size()+")");
			}
		}
	}

	// ============================ reporting ============================
	static List<Cand> ranked(List<Cand> list,final boolean lifetime)
	{
		List<Cand> s=new ArrayList<Cand>(list);
		Collections.sort(s,new Comparator<Cand>()
		{
			public int compare(Cand x,Cand y)
			{
				double rx=lifetime?x.life.rate():x.cur.rate(), ry=lifetime?y.life.rate():y.cur.rate();
				int c=Double.compare(ry,rx);
				return c!=0 ? c : x.key().compareTo(y.key());
			}
		});
		return s;
	}
	static String table(String title,List<Cand> rankedList,boolean lifetime,int max)
	{
		StringBuilder sb=new StringBuilder();
		sb.append(title).append("\n");
		sb.append("  (* win rate is weighted: "+Math.round(EMPTY_SHARE*100)+"% from empty-board games, the rest from random openings; W-D-L counts every game)\n");
		sb.append(String.format("  %-4s %-58s %6s %12s %9s %9s%n","rank","constants (threatBase[3]=1000, weightGrounded=4)","games","W-D-L","win rate*","+/- 95%"));
		int rank=1;
		for(Cand c : rankedList)
		{
			if( rank>max ) break;
			Stat s=lifetime?c.life:c.cur;
			double p=s.rate();
			int g=s.games();
			double se=g==0?0:1.96*Math.sqrt(Math.max(p*(1-p),0.09)/s.neff());
			String tag=c.isBase()?"  <- your current constants":Arrays.equals(c.g,OLD6_OFF)?"  <- earlier depth 6 winner, extra terms off":"";
			sb.append(String.format("  %-4d %-58s %6d %12s %8.1f%% %8.1f%%%s%n",rank++,c.desc(),g,s.w+"-"+s.d+"-"+s.l,p*100,se*100,tag));
		}
		return sb.toString();
	}
	static String h2hMatrix(List<Cand> rankedList,List<Cand> origOrder,H2H h)
	{
		StringBuilder sb=new StringBuilder("  head to head: row's score % against column (numbers = rank in the table above)\n        ");
		for(int j=0;j<rankedList.size();j++) sb.append(String.format("%5d",j+1));
		sb.append("\n");
		for(int i=0;i<rankedList.size();i++)
		{
			int a=origOrder.indexOf(rankedList.get(i));
			sb.append(String.format("  %4d  ",i+1));
			for(int j=0;j<rankedList.size();j++)
			{
				int b=origOrder.indexOf(rankedList.get(j));
				if( a==b || h.wt[a][b]==0 ) sb.append("    -");
				else sb.append(String.format("%5.0f",h.pts[a][b]/h.wt[a][b]*100));
			}
			sb.append("\n");
		}
		return sb.toString();
	}
	static String describe(Integer r,boolean champIsP1) // champion's result in an empty-board game
	{
		if( r==null ) return "not played";
		if( r==0 ) return "draw";
		return ((r==1)==champIsP1) ? "champion won" : "champion lost";
	}
	static String paste(Cand c)
	{
		return "\tprivate final int weightGrounded="+WG+";\n"
			+"\tprivate final int weightOneBelow="+c.g[1]+";\n"
			+"\tprivate final int weightTwoBelow="+c.g[2]+";\n"
			+"\tprivate final int[] threatBase={0,0,0,"+B3+","+c.g[0]+","+c.g[0]+"};\n"
			+"\tprivate final int wastePerPiece="+c.g[3]+";\n"
			+"\tprivate final int floatTwoFourBonus="+c.g[4]+";\n"
			+"\tprivate final int aboveEnemyFourPercent="+c.g[5]+";\n";
	}

	// ============================ genetic algorithm ============================
	static Cand select(List<Cand> rankedPop,Random r) // best of TOURNEY_K random members (list is ranked best first)
	{
		int best=rankedPop.size();
		for(int i=0;i<TOURNEY_K;i++) best=Math.min(best,r.nextInt(rankedPop.size()));
		return rankedPop.get(best);
	}
	// phase A start: the reference sets, then a Latin hypercube (every gene cut in k slices, each slice used once) so the whole range is covered
	static List<Cand> initialPopulationA(Random r,Map<String,Cand> all,Space sp)
	{
		List<Cand> pop=new ArrayList<Cand>();
		for(int[] s : SEEDS_A)
		{
			if( pop.size()>=POP_A ) break;
			Cand c=getOrMake(all,s);
			if( !pop.contains(c) ) pop.add(c);
		}
		int k=POP_A-pop.size();
		if( k>0 )
		{
			List<List<Integer>> perm=new ArrayList<List<Integer>>();
			for(int gene=0;gene<GENES;gene++)
			{
				List<Integer> p=new ArrayList<Integer>();
				for(int i=0;i<k;i++) p.add(i);
				Collections.shuffle(p,r);
				perm.add(p);
			}
			for(int i=0;i<k;i++)
			{
				double[] raw=new double[GENES];
				for(int gene=0;gene<GENES;gene++) raw[gene]=sp.fromUnit(gene,(perm.get(gene).get(i)+r.nextDouble())/k);
				Cand c=sp.make(raw);
				if( all.containsKey(c.key()) ) continue;
				all.put(c.key(),c);
				pop.add(c);
			}
		}
		while( pop.size()<POP_A ) { Cand c=sp.random(r); if( !all.containsKey(c.key()) ) { all.put(c.key(),c); pop.add(c); } }
		return pop;
	}
	// runs generations. anchor==null: exactly maxGens generations. anchor!=null (phase B): adaptive, see the header
	static List<Cand> runGA(Phase ph,Space sp,String tag,List<Cand> pop0,Map<String,Cand> all,Random rnd,int rounds,int elites,int immigrants,int minGens,int maxGens,double mutStart,double mutEnd,Cand anchor) throws Exception
	{
		List<Cand> pop=pop0;
		int popSize=pop0.size();
		double bestEdge=-1;
		int lastImprove=0;
		for(int gen=1;gen<=maxGens;gen++)
		{
			for(Cand c : pop) c.cur.reset();
			List<Match> matches=new ArrayList<Match>();
			for(int r=0;r<rounds;r++) // random pairings, every member plays about `rounds` matches
			{
				List<Integer> idx=new ArrayList<Integer>();
				for(int i=0;i<pop.size();i++) idx.add(i);
				Collections.shuffle(idx,rnd);
				for(int i=0;i+1<idx.size();i+=2) matches.add(new Match(idx.get(i),idx.get(i+1),rnd.nextLong(),emptyWeight(1)));
			}
			System.out.println(tag+" generation "+gen+"/"+maxGens+": "+matches.size()+" matches");
			playMatches(ph,tag+" gen "+gen,pop,matches,new H2H(pop.size()),false);
			List<Cand> rk=ranked(pop,false);
			double[] avg=new double[GENES];
			for(Cand c : pop) for(int i=0;i<GENES;i++) avg[i]+=c.g[i]/(double)pop.size();
			System.out.println(table(tag+" generation "+gen+" (top 5 of "+pop.size()+"; population average b4="+Math.round(avg[0])+" w1="+Math.round(avg[1]*10)/10.0+" w2="+Math.round(avg[2]*10)/10.0+" waste="+Math.round(avg[3])+" fl2="+Math.round(avg[4])+" pct="+Math.round(avg[5]*10)/10.0+")",rk,false,5));
			boolean stop=false;
			if( anchor!=null )
			{
				// the best of this generation play the anchor (depth 6 winner), that measures real progress (fitness alone is relative to the crowd)
				List<Cand> chal=new ArrayList<Cand>();
				chal.add(anchor);
				for(Cand c : rk) if( c!=anchor && chal.size()<=CHALLENGERS ) chal.add(c);
				List<Match> cm=new ArrayList<Match>();
				for(int i=1;i<chal.size();i++)
					for(int k=0;k<ANCHOR_MATCHES;k++) cm.add(new Match(i,0,rnd.nextLong(),k==0?emptyWeight(ANCHOR_MATCHES):0));
				playMatches(ph,tag+" vs anchor",chal,cm,new H2H(chal.size()),true);
				Cand leader=null;
				for(Cand c : all.values()) if( c!=anchor && c.vsA.games()>0 && (leader==null || c.vsA.rate()>leader.vsA.rate()) ) leader=c;
				double edge=leader==null?0:leader.vsA.rate();
				System.out.println(String.format("  best challenger so far vs the depth 6 winner (at depth %d): %.1f%% weighted over %d games  [%s]  (significant = %.0f%%)",ph.depth,edge*100,leader==null?0:leader.vsA.games(),leader==null?"-":leader.desc(),SIGNIFICANT_EDGE*100));
				if( edge>bestEdge+0.01 ) { bestEdge=edge; lastImprove=gen; }
				if( gen>=minGens )
				{
					if( edge<SIGNIFICANT_EDGE ) { stop=true; System.out.println("  -> no significant improvement over the depth 6 winner after "+gen+" generations, stopping early."); }
					else if( gen-lastImprove>=PATIENCE_B ) { stop=true; System.out.println("  -> the edge has not grown for "+PATIENCE_B+" generations, stopping."); }
					else System.out.println("  -> still improving, continuing.");
				}
			}
			if( gen==maxGens || stop ) break;
			// next generation: anchor, elites, immigrants, then children of selected parents
			double scale=mutStart-(mutStart-mutEnd)*(gen-1)/Math.max(1,maxGens-2);
			if( scale<mutEnd ) scale=mutEnd;
			List<Cand> next=new ArrayList<Cand>();
			Set<String> used=new HashSet<String>();
			if( anchor!=null ) { next.add(anchor); used.add(anchor.key()); }
			int added=0;
			for(Cand c : rk) { if( added>=elites ) break; if( c==anchor ) continue; next.add(c); used.add(c.key()); added++; }
			for(int i=0;i<immigrants && next.size()<popSize;i++)
				for(int t=0;t<50;t++) { Cand c=sp.random(rnd); if( used.add(c.key()) ) { next.add(getOrMake(all,c.g)); break; } }
			while( next.size()<popSize )
			{
				Cand child=null;
				for(int t=0;t<50;t++)
				{
					Cand c=sp.crossover(select(rk,rnd),select(rk,rnd),rnd);
					if( rnd.nextDouble()<MUTATION_P || used.contains(c.key()) ) c=sp.mutate(c,scale,rnd);
					if( !used.contains(c.key()) ) { child=c; break; }
				}
				if( child==null ) child=sp.random(rnd);
				if( !used.add(child.key()) ) continue;
				next.add(getOrMake(all,child.g)); // same constants tried before: reuse so its lifetime record keeps growing
			}
			pop=next;
		}
		return pop;
	}

	// ============================ final round robin ============================
	static final class Final { List<Cand> top,fin; H2H h; Cand champ; String text; }
	static Final finalRoundRobin(Phase ph,String title,Map<String,Cand> all,int finalists,int matchesPerPair,List<Cand> forced,Random rnd) throws Exception
	{
		List<Cand> top=new ArrayList<Cand>(ranked(new ArrayList<Cand>(all.values()),true).subList(0,Math.min(finalists,all.size())));
		for(Cand f : forced) if( !top.contains(f) ) top.add(f);
		for(Cand c : top) c.cur.reset();
		List<Match> matches=new ArrayList<Match>();
		for(int i=0;i<top.size();i++)
			for(int j=i+1;j<top.size();j++)
				for(int k=0;k<matchesPerPair;k++) matches.add(new Match(i,j,rnd.nextLong(),k==0?emptyWeight(matchesPerPair):0)); // empty-board games once per pair, carrying EMPTY_SHARE of the pair's weight
		Final f=new Final();
		f.top=top; f.h=new H2H(top.size());
		System.out.println(title+": final round robin, "+top.size()+" candidates, "+matches.size()+" matches");
		playMatches(ph,title+" final",top,matches,f.h,false);
		f.fin=ranked(top,false);
		f.champ=f.fin.get(0);
		f.text=table(title+" FINAL ROUND ROBIN (per pair: "+matchesPerPair*2+" random-opening games + 2 empty-board games)",f.fin,false,f.fin.size())+h2hMatrix(f.fin,top,f.h);
		System.out.println(f.text);
		return f;
	}
	static String verdict(Phase ph,Final f,Cand[] refs,String[] names)
	{
		StringBuilder sb=new StringBuilder();
		int ci=f.top.indexOf(f.champ);
		for(int q=0;q<refs.length;q++)
		{
			int bi=f.top.indexOf(refs[q]);
			if( bi<0 ) continue;
			if( f.champ==refs[q] ) { sb.append("The champion IS "+names[q]+".\n"); continue; }
			if( f.h.wt[ci][bi]==0 ) continue;
			double p=f.h.pts[ci][bi]/f.h.wt[ci][bi];
			double neff=f.h.wt[ci][bi]*f.h.wt[ci][bi]/f.h.wt2[ci][bi];
			double se=1.96*Math.sqrt(Math.max(p*(1-p),0.09)/neff);
			sb.append(String.format("Champion vs %s: %.1f%% +/- %.1f%% (weighted: %d%% empty-board games, rest random openings).%s%n",names[q],p*100,se*100,Math.round(EMPTY_SHARE*100),(p-se>0.5 && neff>=20)?" Clearly better.":" Not clearly better (within noise); more games would settle it."));
			sb.append("  empty-board games: champion as player 1 -> "+describe(ph.emptyCache.get(f.champ.key()+">"+refs[q].key()),true)+", "+names[q]+" as player 1 -> "+describe(ph.emptyCache.get(refs[q].key()+">"+f.champ.key()),false)+"\n");
		}
		return sb.toString();
	}

	static void bench() throws Exception
	{
		int[] depths={DEPTH_A,DEPTH_B}, tts={TT_A,TT_B};
		for(int i=0;i<2;i++)
		{
			Engine[] e=new Engine[] {new Engine(M,N,depths[i],tts[i]),new Engine(M,N,depths[i],tts[i])};
			Cand base=new Cand(BASE);
			e[0].configure(base); e[1].configure(base);
			long t=System.nanoTime();
			int r=playGame(e,0,0L,0);
			System.out.println("depth "+depths[i]+": empty-board game took "+(System.nanoTime()-t)/1000000000.0+" s (result "+r+")");
			t=System.nanoTime();
			r=playGame(e,0,7L,OPENING_TURNS);
			System.out.println("depth "+depths[i]+": random-opening game took "+(System.nanoTime()-t)/1000000000.0+" s (result "+r+")");
		}
	}

	public static void main(String[] args) throws Exception
	{
		if( args.length>0 && args[0].equals("bench") ) { bench(); return; }
		if( args.length>0 && args[0].equals("quick") ) // tiny run through both phases (low depths) to check everything works
		{
			DEPTH_A=4; TT_A=100003; POP_A=8; GENS_A=2; ROUNDS_A=1; ELITES_A=1; IMMIGRANTS_A=1; FINALISTS_A=3; FINAL_MATCHES_A=1; SEEDS_FOR_B=3;
			DEPTH_B=5; TT_B=100003; POP_B=6; ROUNDS_B=1; ELITES_B=1; IMMIGRANTS_B=1; MIN_GENS_B=2; MAX_GENS_B=3; SIGNIFICANT_EDGE=0.0; PATIENCE_B=1;
			CHALLENGERS=2; ANCHOR_MATCHES=1; FINALISTS_B=3; FINAL_MATCHES_B=1;
		}
		System.out.println("Connect5 tuner (genetic algorithm, 2 phases): board "+M+"x"+N+", seed "+MASTER_SEED);
		Random rnd=new Random(MASTER_SEED);
		Space gs=Space.global();

		// ======================= phase A: depth 6, whole range =======================
		Phase A=new Phase("PHASE A",DEPTH_A,TT_A);
		Map<String,Cand> allA=new LinkedHashMap<String,Cand>();
		List<Cand> popA=initialPopulationA(rnd,allA,gs);
		runGA(A,gs,"A",popA,allA,rnd,ROUNDS_A,ELITES_A,IMMIGRANTS_A,GENS_A,GENS_A,MUT_START_A,MUT_END_A,null);
		List<Cand> forcedA=new ArrayList<Cand>();
		forcedA.add(getOrMake(allA,BASE));
		forcedA.add(getOrMake(allA,OLD6_OFF));
		Final fa=finalRoundRobin(A,"PHASE A (depth "+DEPTH_A+")",allA,FINALISTS_A,FINAL_MATCHES_A,forcedA,rnd);
		Cand baseA=getOrMake(allA,BASE), old6A=getOrMake(allA,OLD6_OFF);
		String verdictA=verdict(A,fa,new Cand[] {baseA,old6A},new String[] {"your current constants","the earlier depth 6 winner with the extra terms off"});
		System.out.println(verdictA);
		String phaseALine="PHASE A done: "+A.gamesPlayed+" games counted, "+clock(System.nanoTime()-START)+" elapsed";
		System.out.println(phaseALine);
		A.close();
		System.gc();

		// ======================= phase B: depth 8, box around the best of phase A =======================
		Phase B=new Phase("PHASE B",DEPTH_B,TT_B);
		List<Cand> seedsB=new ArrayList<Cand>();
		for(int i=0;i<Math.min(SEEDS_FOR_B,fa.fin.size());i++) seedsB.add(fa.fin.get(i));
		Space sb=gs.around(seedsB,0.25,2);
		System.out.println("phase B search box (around the best "+seedsB.size()+" of phase A):\n"+sb.describe());
		Map<String,Cand> allB=new LinkedHashMap<String,Cand>();
		Cand anchor=getOrMake(allB,fa.champ.g);		// the depth 6 winner, replayed at depth 8
		List<Cand> popB=new ArrayList<Cand>();
		popB.add(anchor);
		for(Cand s : seedsB) { Cand c=getOrMake(allB,s.g); if( !popB.contains(c) ) popB.add(c); }
		Cand baseB=getOrMake(allB,BASE);
		if( !popB.contains(baseB) ) popB.add(baseB);
		for(int tries=0;popB.size()<POP_B && tries<500;tries++)
		{
			Cand src=seedsB.get(rnd.nextInt(seedsB.size()));
			Cand c=sb.mutate(src,0.7,rnd);
			if( allB.containsKey(c.key()) ) continue;
			popB.add(getOrMake(allB,c.g));
		}
		runGA(B,sb,"B",popB,allB,rnd,ROUNDS_B,ELITES_B,IMMIGRANTS_B,MIN_GENS_B,MAX_GENS_B,MUT_START_B,MUT_END_B,anchor);
		List<Cand> forcedB=new ArrayList<Cand>();
		forcedB.add(anchor);
		forcedB.add(baseB);
		Final fb=finalRoundRobin(B,"PHASE B (depth "+DEPTH_B+")",allB,FINALISTS_B,FINAL_MATCHES_B,forcedB,rnd);
		String verdictB=verdict(B,fb,new Cand[] {anchor,baseB},new String[] {"the depth 6 winner (replayed at depth "+DEPTH_B+")","your current constants"});
		System.out.println(verdictB);

		// ======================= final report =======================
		System.out.println("\n==================================== FINAL RESULTS ====================================");
		System.out.println("total time "+clock(System.nanoTime()-START)+", games counted: phase A "+A.gamesPlayed+", phase B "+B.gamesPlayed);
		long p1=GAMES_P1.get(), p2=GAMES_P2.get(), dr=GAMES_DRAW.get();
		long tot=Math.max(1,p1+p2+dr);
		System.out.println(String.format("all games actually played: player 1 won %.1f%%, player 2 won %.1f%%, draws %.1f%% (colours are swapped in every pair so this cancels out)",p1*100.0/tot,p2*100.0/tot,dr*100.0/tot));
		System.out.println();
		System.out.println(fa.text);
		System.out.println(verdictA);
		System.out.println(fb.text);
		System.out.println(verdictB);
		System.out.println("Depth "+DEPTH_B+" champion"+(fb.champ==anchor?" (= the depth "+DEPTH_A+" winner, nothing better found at depth "+DEPTH_B+")":"")+" - paste into Connect5.java (ALL lines together, replacing the old weight/threatBase/extra-term lines):");
		System.out.println(paste(fb.champ));
		if( fb.champ!=anchor )
		{
			System.out.println("Depth "+DEPTH_A+" champion (use this if you play at depth "+DEPTH_A+"):");
			System.out.println(paste(fa.champ));
		}
		B.close();
	}
}