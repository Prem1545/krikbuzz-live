import { useCallback, useEffect, useRef, useState } from 'react';
import { Client } from '@stomp/stompjs';
import './App.css';
import AskMatch from './components/AskMatch';
import AuthPanel from './components/AuthPanel';
import {
  apiClient,
  clearStoredAuth,
  extractErrorMessage,
  getStoredAuth,
  getWsBaseUrl,
  saveStoredAuth,
} from './services/api';

const OFFLINE_SNAPSHOT_KEY = 'krikbuzzOfflineSnapshot';

function getOfflineSnapshot() {
  try {
    const raw = localStorage.getItem(OFFLINE_SNAPSHOT_KEY);
    return raw ? JSON.parse(raw) : null;
  } catch {
    return null;
  }
}

function App() {
  const [match, setMatch] = useState(null);
  const [score, setScore] = useState(null);
  const [deliveries, setDeliveries] = useState([]);
  const [connectionStatus, setConnectionStatus] = useState('CONNECTING');
  const [theme, setTheme] = useState('light');
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState('');
  const [isOffline, setIsOffline] = useState(
    typeof navigator !== 'undefined' ? !navigator.onLine : false
  );
  const [usingCachedScorecard, setUsingCachedScorecard] = useState(false);
  const [wicketAlerts, setWicketAlerts] = useState(
    typeof Notification !== 'undefined' && Notification.permission === 'granted'
  );
  const [wicketToast, setWicketToast] = useState('');
  const [scrolled, setScrolled] = useState(false);

  const [auth, setAuth] = useState(() => getStoredAuth());

  const [overPredictions, setOverPredictions] = useState([]);
  const [selectedBucket, setSelectedBucket] = useState('');
  const [predictionLoading, setPredictionLoading] = useState(false);
  const [predictionErrorState, setPredictionErrorState] = useState(null);
  const [predictionSuccessState, setPredictionSuccessState] = useState(null);

  const [leaderboard, setLeaderboard] = useState([]);
  const [leaderboardLoading, setLeaderboardLoading] = useState(true);
  const [leaderboardError, setLeaderboardError] = useState('');

  const [chatMessages, setChatMessages] = useState([]);
  const [chatInput, setChatInput] = useState('');
  const [chatLoading, setChatLoading] = useState(false);
  const [chatError, setChatError] = useState('');

  const lastSeqRef = useRef(0);
  const chatBoxRef = useRef(null);
  const wicketAlertsRef = useRef(false);

  useEffect(() => {
    wicketAlertsRef.current = wicketAlerts;
  }, [wicketAlerts]);

  useEffect(() => {
    if (!wicketToast) return;
    const timer = setTimeout(() => setWicketToast(''), 6000);
    return () => clearTimeout(timer);
  }, [wicketToast]);

  useEffect(() => {
    const handleOnline = () => setIsOffline(false);
    const handleOffline = () => setIsOffline(true);
    const handleScroll = () => setScrolled(window.scrollY > 24);
    window.addEventListener('online', handleOnline);
    window.addEventListener('offline', handleOffline);
    window.addEventListener('scroll', handleScroll, { passive: true });
    handleScroll();
    return () => {
      window.removeEventListener('online', handleOnline);
      window.removeEventListener('offline', handleOffline);
      window.removeEventListener('scroll', handleScroll);
    };
  }, []);

  // Persist latest scorecard and recent deliveries for offline viewing.
  useEffect(() => {
    if (!match || !score) return;
    try {
      localStorage.setItem(
        OFFLINE_SNAPSHOT_KEY,
        JSON.stringify({
          match,
          score,
          deliveries: deliveries.slice(-10),
          savedAt: new Date().toISOString()
        })
      );
    } catch {
      // Ignore storage quota errors.
    }
  }, [match, score, deliveries]);

  const handleLogout = useCallback(() => {
    clearStoredAuth();
    setAuth(null);
    setPredictionErrorState(null);
    setPredictionSuccessState(null);
    setSelectedBucket('');
    setChatInput('');
    setChatError('');
  }, []);

  // Validate stored Bearer token on initial load.
  useEffect(() => {
    if (!auth?.token) return;
    let active = true;

    apiClient.get('/api/auth/me')
      .then((res) => {
        if (!active) return;
        const updated = { token: auth.token, user: res.data };
        saveStoredAuth(updated);
        setAuth(updated);
      })
      .catch((err) => {
        if (!active) return;
        if (err?.response?.status === 401) {
          handleLogout();
        }
      });

    return () => {
      active = false;
    };
  }, [auth?.token, handleLogout]);

  // Auto-scroll chat box when new messages arrive.
  useEffect(() => {
    if (chatBoxRef.current) {
      chatBoxRef.current.scrollTop = chatBoxRef.current.scrollHeight;
    }
  }, [chatMessages.length]);

  // Load demo match metadata.
  useEffect(() => {
    let active = true;

    apiClient.get('/api/matches')
      .then((response) => {
        if (!active) return;

        const demoMatch = response.data.find(
          (item) => item.slug === 'demo'
        );

        if (!demoMatch) {
          setError('Demo match not found.');
          return;
        }

        setMatch(demoMatch);
        setUsingCachedScorecard(false);
      })
      .catch(() => {
        if (!active) return;
        const cached = getOfflineSnapshot();
        if (cached?.match && cached?.score) {
          setMatch(cached.match);
          setScore(cached.score);
          setDeliveries(Array.isArray(cached.deliveries) ? cached.deliveries : []);
          setUsingCachedScorecard(true);
          setError('');
        } else {
          setError('Unable to connect to the cricket server.');
        }
      })
      .finally(() => {
        if (active) setLoading(false);
      });

    return () => {
      active = false;
    };
  }, []);

  const matchId = match?.id;
  const matchSlug = match?.slug;

  const refreshMatchState = useCallback(async () => {
    if (!matchSlug) return;
    try {
      const [scoreRes, predRes, lbRes] = await Promise.all([
        apiClient.get(`/api/matches/${matchSlug}/score`),
        apiClient.get(`/api/matches/${matchSlug}/predictions`),
        apiClient.get(`/api/matches/${matchSlug}/leaderboard`),
      ]);
      setScore(scoreRes.data);
      setOverPredictions(Array.isArray(predRes.data) ? predRes.data : []);
      setLeaderboard(Array.isArray(lbRes.data) ? lbRes.data : []);
    } catch (err) {
      console.error('Unable to refresh match state:', err);
    }
  }, [matchSlug]);

  // Initial load + native /ws?matchId=<slug>&since=<seq> with ordered replay + STOMP chat.
  useEffect(() => {
    if (!matchId || !matchSlug) return;

    let active = true;
    let ws = null;
    let reconnectTimer = null;
    let reconnectAttempt = 0;
    let stompClient = null;

    function applyBallEvent(event) {
      if (!active || event?.type !== 'ball') return;

      const seq = Number(event.seq ?? event.eventSequence ?? 0);
      if (seq > lastSeqRef.current) {
        lastSeqRef.current = seq;
      }

      if (event.score) {
        setScore(event.score);
        setUsingCachedScorecard(false);
      }

      if (event.wicket) {
        const wicketMsg = `WICKET! ${event.batter || 'Batter'} dismissed by ${event.bowler || 'Bowler'} (${event.overNumber}.${event.ballNumber})`;
        setWicketToast(wicketMsg);
        if (
          wicketAlertsRef.current &&
          typeof Notification !== 'undefined' &&
          Notification.permission === 'granted'
        ) {
          try {
            new Notification('Krikbuzz Live — Wicket!', {
              body: wicketMsg,
              icon: '/favicon.svg'
            });
          } catch {
            // Ignore notification runtime restrictions.
          }
        }
      }

      if (event.matchStatus) {
        setMatch((previous) =>
          previous ? { ...previous, status: event.matchStatus } : previous
        );
      }

      setDeliveries((previous) => {
        const normalized = {
          ...event,
          eventSequence: seq,
        };
        const filtered = previous.filter(
          (item) => Number(item.eventSequence) !== seq
        );
        return [...filtered, normalized]
          .sort((a, b) => Number(a.eventSequence) - Number(b.eventSequence))
          .slice(-10);
      });
    }

    function openBallWebSocket() {
      if (!active) return;

      const wsUrl = `${getWsBaseUrl()}/ws?matchId=${encodeURIComponent(
        matchSlug
      )}&since=${lastSeqRef.current}`;

      ws = new WebSocket(wsUrl);

      ws.onopen = () => {
        if (!active) return;
        reconnectAttempt = 0;
        setConnectionStatus('CONNECTED');
      };

      ws.onmessage = (messageEvent) => {
        try {
          const payload = JSON.parse(messageEvent.data);
          applyBallEvent(payload);
        } catch (err) {
          console.error('Invalid WebSocket payload:', err);
        }
      };

      ws.onerror = () => {
        if (active) setConnectionStatus('RECONNECTING');
      };

      ws.onclose = () => {
        if (!active) return;
        setConnectionStatus('RECONNECTING');
        const delayMs = Math.min(5000, 1000 * Math.pow(2, reconnectAttempt));
        reconnectAttempt += 1;
        reconnectTimer = setTimeout(openBallWebSocket, delayMs);
      };
    }

    async function bootstrapLiveMatch() {
      try {
        const [scoreRes, ballsRes] = await Promise.all([
          apiClient.get(`/api/matches/${matchSlug}/score`),
          apiClient.get(`/api/matches/${matchSlug}/balls?since=0`),
        ]);

        if (!active) return;

        setScore(scoreRes.data);

        const ballData = Array.isArray(ballsRes.data)
          ? ballsRes.data
          : ballsRes.data?.balls || [];

        if (ballData.length > 0) {
          const maxSeq = Number(
            ballData[ballData.length - 1].eventSequence || 0
          );
          lastSeqRef.current = maxSeq;
        }

        setDeliveries(ballData.slice(-10));
      } catch (err) {
        console.error('Unable to load initial match data:', err);
      }

      try {
        const chatResponse = await apiClient.get(
          `/api/matches/${matchSlug}/chat`
        );

        if (!active) return;

        setChatMessages(
          Array.isArray(chatResponse.data) ? chatResponse.data : []
        );
        setChatError('');
      } catch (err) {
        console.error('Unable to load chat history:', err);
        if (active) setChatError('Unable to load previous chat messages.');
      }

      if (!active) return;

      openBallWebSocket();

      // STOMP carries real-time fan chat and async AI commentary upgrades.
      const stompUrl = `${getWsBaseUrl()}/stomp`;
      stompClient = new Client({
        brokerURL: stompUrl,
        reconnectDelay: 5000,
        heartbeatIncoming: 10000,
        heartbeatOutgoing: 10000,

        onConnect: () => {
          if (!active) return;

          stompClient.subscribe(
            `/topic/matches/${matchSlug}`,
            (message) => {
              const update = JSON.parse(message.body);
              if (update.inningsSummary) {
                setScore((previous) =>
                  previous ? { ...previous, inningsSummary: update.inningsSummary } : previous
                );
              }
              if (update.eventSequence === undefined) return;
              const seq = Number(update.eventSequence);

              setDeliveries((previous) =>
                previous.map((ball) =>
                  Number(ball.eventSequence) === seq
                    ? { ...ball, commentary: update.commentary }
                    : ball
                )
              );
            }
          );

          stompClient.subscribe(
            `/topic/matches/${matchSlug}/chat`,
            (message) => {
              const incomingMessage = JSON.parse(message.body);

              setChatMessages((previous) => {
                if (previous.some((item) => item.id === incomingMessage.id)) {
                  return previous;
                }
                return [...previous, incomingMessage].slice(-100);
              });
            }
          );
        },
      });

      stompClient.activate();
    }

    bootstrapLiveMatch();

    return () => {
      active = false;
      if (reconnectTimer) clearTimeout(reconnectTimer);
      if (ws) ws.close();
      if (stompClient) stompClient.deactivate();
    };
  }, [matchId, matchSlug]);

  // Refresh predictions periodically.
  useEffect(() => {
    if (!matchSlug) return;

    let active = true;

    async function loadOverPredictions() {
      try {
        const response = await apiClient.get(
          `/api/matches/${matchSlug}/predictions`
        );

        if (!active) return;

        setOverPredictions(
          Array.isArray(response.data)
            ? response.data
            : response.data?.predictions || []
        );
      } catch (err) {
        console.error('Unable to load over predictions:', err);
      }
    }

    loadOverPredictions();
    const interval = setInterval(loadOverPredictions, 4000);

    return () => {
      active = false;
      clearInterval(interval);
    };
  }, [matchSlug]);

  // Refresh leaderboard periodically.
  useEffect(() => {
    if (!matchSlug) return;

    let active = true;

    async function loadLeaderboard() {
      try {
        const response = await apiClient.get(
          `/api/matches/${matchSlug}/leaderboard`
        );

        if (!active) return;

        setLeaderboard(
          Array.isArray(response.data)
            ? response.data
            : response.data?.leaderboard || []
        );
        setLeaderboardError('');
      } catch (err) {
        console.error('Unable to load leaderboard:', err);
        if (active) {
          setLeaderboardError('Unable to load leaderboard. Please try again.');
        }
      } finally {
        if (active) setLeaderboardLoading(false);
      }
    }

    loadLeaderboard();
    const interval = setInterval(loadLeaderboard, 5000);

    return () => {
      active = false;
      clearInterval(interval);
    };
  }, [matchSlug]);

  const currentInnings = score?.inningsNumber || 1;
  const firstInnings = currentInnings === 1;

  const firstTeam = match?.teamA || 'Team A';
  const secondTeam = match?.teamB || 'Team B';

  const matchStatus =
    score?.matchStatus || match?.status || 'LOADING';

  const isCompleted = matchStatus.toUpperCase() === 'COMPLETED';
  const legalBalls = Number(score?.legalBalls ?? 0);

  const inningsEnded =
    legalBalls >= 120 || Number(score?.wickets ?? 0) >= 10;

  const latestBallInCurrentInnings = [...deliveries]
    .reverse()
    .find(
      (ball) => Number(ball.inningsNumber) === Number(currentInnings)
    );

  // Align open prediction window with OverPredictionService.getOpenOver.
  let predictionInnings = currentInnings;
  let openOver = 0;
  let canPredict = Boolean(score) && !isCompleted;

  if (currentInnings === 1) {
    if (
      inningsEnded ||
      (latestBallInCurrentInnings &&
        Number(latestBallInCurrentInnings.overNumber) >= 19)
    ) {
      predictionInnings = 2;
      openOver = 0;
    } else {
      predictionInnings = 1;
      openOver = latestBallInCurrentInnings
        ? Number(latestBallInCurrentInnings.overNumber) + 1
        : 0;
    }
  } else if (
    inningsEnded ||
    (latestBallInCurrentInnings &&
      Number(latestBallInCurrentInnings.overNumber) >= 19)
  ) {
    canPredict = false;
    openOver = 19;
  } else {
    predictionInnings = 2;
    openOver = latestBallInCurrentInnings
      ? Number(latestBallInCurrentInnings.overNumber) + 1
      : 0;
  }

  const predictionWindowKey = `${predictionInnings}-${openOver}`;
  const predictionError =
    predictionErrorState?.key === predictionWindowKey
      ? predictionErrorState.message
      : '';
  const predictionSuccess =
    predictionSuccessState?.key === predictionWindowKey
      ? predictionSuccessState.message
      : '';

  const currentUserName = auth?.user?.username || auth?.user?.name;

  const myOverPrediction = overPredictions.find(
    (prediction) =>
      currentUserName &&
      prediction.username === currentUserName &&
      Number(prediction.innings) === Number(predictionInnings) &&
      Number(prediction.over) === Number(openOver)
  );

  async function handleChatSubmit(event) {
    event.preventDefault();

    if (!auth?.token) {
      setChatError('Please sign in to send chat messages.');
      return;
    }

    if (!matchSlug) {
      setChatError('Match information is not available.');
      return;
    }

    const cleanMessage = chatInput.trim();

    if (!cleanMessage) {
      setChatError('Please enter a message.');
      return;
    }

    if (cleanMessage.length > 500) {
      setChatError('Message cannot exceed 500 characters.');
      return;
    }

    try {
      setChatLoading(true);
      setChatError('');

      const response = await apiClient.post(
        `/api/matches/${matchSlug}/chat`,
        { text: cleanMessage }
      );

      setChatMessages((previous) => {
        if (previous.some((item) => item.id === response.data.id)) {
          return previous;
        }
        return [...previous, response.data].slice(-100);
      });

      setChatInput('');
    } catch (err) {
      if (err?.response?.status === 401) {
        handleLogout();
      }
      setChatError(
        extractErrorMessage(
          err,
          'Unable to send your message. Please try again.'
        )
      );
    } finally {
      setChatLoading(false);
    }
  }

  async function handlePredictionSubmit(event) {
    event.preventDefault();

    if (!auth?.token) {
      setPredictionErrorState({
        key: predictionWindowKey,
        message: 'Please sign in before predicting.'
      });
      return;
    }

    if (!matchSlug || !score) {
      setPredictionErrorState({
        key: predictionWindowKey,
        message: 'Match information is not available.'
      });
      return;
    }

    if (!selectedBucket) {
      setPredictionErrorState({
        key: predictionWindowKey,
        message: 'Please select a runs bucket.'
      });
      return;
    }

    if (isCompleted || !canPredict) {
      setPredictionErrorState({
        key: predictionWindowKey,
        message: 'This prediction window is closed. The target over has started.'
      });
      return;
    }

    if (myOverPrediction) {
      setPredictionErrorState({
        key: predictionWindowKey,
        message: 'You have already predicted this over.'
      });
      return;
    }

    try {
      setPredictionLoading(true);
      setPredictionErrorState(null);
      setPredictionSuccessState(null);

      const response = await apiClient.post(
        `/api/matches/${matchSlug}/predictions`,
        {
          innings: predictionInnings,
          over: openOver,
          bucket: selectedBucket
        }
      );

      setOverPredictions((previous) => [
        ...previous.filter((item) => item.id !== response.data.id),
        response.data
      ]);

      setSelectedBucket('');

      setPredictionSuccessState({
        key: predictionWindowKey,
        message: `Your prediction for Innings ${predictionInnings}, Over ${openOver + 1} has been saved!`
      });
    } catch (err) {
      if (err?.response?.status === 401) {
        handleLogout();
      }
      setPredictionErrorState({
        key: predictionWindowKey,
        message: extractErrorMessage(
          err,
          'Unable to submit your prediction. Please try again.'
        )
      });
    } finally {
      setPredictionLoading(false);
    }
  }

  function toggleTheme() {
    setTheme((current) => (current === 'light' ? 'dark' : 'light'));
  }

  async function toggleWicketAlerts() {
    if (wicketAlerts) {
      setWicketAlerts(false);
      return;
    }
    if (typeof Notification !== 'undefined' && Notification.permission === 'default') {
      try {
        await Notification.requestPermission();
      } catch {
        // Fall back to in-app wicket alert banner.
      }
    }
    setWicketAlerts(true);
  }

  function getBallLabel(ball) {
    if (ball.wicket) return 'W';

    if (ball.extraType) {
      return ball.extraType === 'WIDE'
        ? 'WD'
        : ball.extraType === 'NO_BALL'
          ? 'NB'
          : 'EX';
    }

    return ball.runs;
  }

  function formatChatTime(timestamp) {
    if (!timestamp) return '';

    return new Date(timestamp).toLocaleTimeString([], {
      hour: '2-digit',
      minute: '2-digit'
    });
  }

  function getMatchResult() {
    if (!score || !isCompleted || currentInnings !== 2) return '';

    if (score.totalRuns >= score.target && score.target > 0) {
      return `${secondTeam} won by ${Math.max(1, 10 - score.wickets)} wickets`;
    }

    if (score.totalRuns === score.firstInningsRuns) {
      return 'Match tied';
    }

    const runsDifference = score.firstInningsRuns - score.totalRuns;
    return `${firstTeam} won by ${runsDifference} runs`;
  }

  const matchResult = score?.matchResult || getMatchResult();

  const connectionClass =
    connectionStatus === 'CONNECTED'
      ? 'is-connected'
      : connectionStatus === 'RECONNECTING'
        ? 'is-reconnecting'
        : 'is-disconnected';

  return (
    <div className="app-container" data-theme={theme}>

      <div className="kb-ambient-bg" aria-hidden="true">
        <div className="kb-blur-orange"></div>
        <div className="kb-blur-cyan"></div>
        <div className="kb-diagonal-lines"></div>
        <div className="kb-geometric-shape"></div>
      </div>

      <div className={`topbar-wrap${scrolled ? ' is-scrolled' : ''}`}>
        <header className="topbar">
          <a href="#live" className="brand">
            <span className="brand-tag">&lt;</span>
            <span>Krikbuzz</span>
            <span className="brand-accent">Live/&gt;</span>
          </a>

          <nav className="nav-links" aria-label="Main navigation">
            <a href="#live">Match</a>
            <a href="#commentary">Commentary</a>
            <a href="#chat">Fan Chat</a>
            <a href="#ask-match">Ask AI</a>
            <a href="#predictions">Predictions</a>
            <a href="#leaderboard">Leaderboard</a>
          </nav>

          <div className="d-flex align-items-center gap-2">
            <button
              type="button"
              className={`nav-icon-btn ${wicketAlerts ? 'is-active' : ''}`}
              onClick={toggleWicketAlerts}
              aria-pressed={wicketAlerts}
              aria-label="Toggle wicket alerts"
              title="Enable wicket notifications"
            >
              <i className={`bi ${wicketAlerts ? 'bi-bell-fill' : 'bi-bell'}`}></i>
              <span className="d-none d-md-inline">
                {wicketAlerts ? 'Alerts On' : 'Wickets'}
              </span>
            </button>

            <button
              type="button"
              className="nav-icon-btn"
              onClick={toggleTheme}
              aria-label="Toggle theme"
            >
              <i className={`bi ${theme === 'light' ? 'bi-moon-stars' : 'bi-sun'}`}></i>
              <span className="d-none d-sm-inline">
                {theme === 'light' ? 'Dark' : 'Light'}
              </span>
            </button>
          </div>
        </header>
      </div>

      <main className="main-container">

        {(isOffline || usingCachedScorecard) && (
          <div className="alert alert-warning d-flex align-items-center justify-content-between mb-3" role="status">
            <span>
              <i className="bi bi-wifi-off me-2"></i>
              Offline mode — showing your last saved scorecard.
            </span>
          </div>
        )}

        {wicketToast && (
          <div className="alert alert-danger d-flex align-items-center justify-content-between mb-3" role="status">
            <span>
              <i className="bi bi-lightning-charge-fill me-2"></i>
              {wicketToast}
            </span>
            <button
              type="button"
              className="btn-close"
              aria-label="Dismiss wicket alert"
              onClick={() => setWicketToast('')}
            ></button>
          </div>
        )}

        <section className="page-heading">
          <div className="live-indicator">
            <span className="live-dot"></span>
            {isCompleted ? 'CRICKET MATCH CENTRE' : 'LIVE CRICKET CENTRE'}
          </div>
          <h1>
            Every Ball. Every <span className="gradient-text">Moment.</span>
          </h1>
          <p>Follow the action, track the live WebSocket feed, predict overs, and ask the AI match analyst.</p>
        </section>

        <AuthPanel
          auth={auth}
          onAuthSuccess={(data) => setAuth(data)}
          onLogout={handleLogout}
          matchSlug={matchSlug}
          onSimulated={refreshMatchState}
        />

        <section id="live" className="match-card">
          <div className="match-card-header">
            <div>
              <div className="match-type">{match?.matchType || 'T20'} MATCH</div>
              <div className="section-label mt-1">
                {match?.venue || 'Loading venue...'}
              </div>
            </div>
            <div className="match-status">
              {!isCompleted && <span className="live-dot"></span>}
              {matchStatus}
            </div>
          </div>

          {loading ? (
            <div className="text-center py-5">
              <div className="spinner-border text-warning"></div>
              <p className="mt-3 text-secondary">Loading match...</p>
            </div>
          ) : error ? (
            <div className="text-center py-5 text-danger" role="alert">
              {error}
            </div>
          ) : (
            <>
              <div className="match-content">
                <div className="team">
                  <div className="team-code">
                    {firstTeam === 'India' ? 'IND' : 'TEAM A'}
                  </div>
                  <div className="team-name">{firstTeam}</div>
                  <div className="team-score">
                    {firstInnings
                      ? score
                        ? `${score.totalRuns}/${score.wickets}`
                        : '—'
                      : `${score?.firstInningsRuns ?? 0}/${score?.firstInningsWickets ?? 0}`}
                  </div>
                  <div className="section-label">
                    {firstInnings
                      ? score ? `${score.overs} Overs` : 'Loading score'
                      : `${score?.firstInningsOvers ?? '0.0'} Overs`}
                  </div>
                </div>

                <div className="score-center">
                  <div className="versus">VS</div>
                  <div className="match-format">{match?.matchType || 'T20'}</div>
                  <div className="section-label mt-2">
                    {isCompleted ? 'FINAL SCORE' : `Innings ${currentInnings}`}
                  </div>
                </div>

                <div className="team">
                  <div className="team-code">
                    {secondTeam === 'Australia' ? 'AUS' : 'TEAM B'}
                  </div>
                  <div className="team-name">{secondTeam}</div>
                  <div className="team-score">
                    {firstInnings
                      ? '—'
                      : score ? `${score.totalRuns}/${score.wickets}` : '—'}
                  </div>
                  <div className="section-label">
                    {firstInnings
                      ? 'Yet to bat'
                      : score ? `${score.overs} Overs` : 'Loading score'}
                  </div>
                </div>
              </div>

              <div className="match-details d-flex justify-content-between flex-wrap gap-2">
                <span>
                  <i className="bi bi-speedometer2 me-2"></i>
                  Run Rate: {score ? Number(score.runRate).toFixed(2) : '—'}
                </span>
                <span className={`connection-pill ${connectionClass}`} role="status">
                  <i className="bi bi-activity"></i>
                  WS: {connectionStatus}
                </span>
              </div>

              {isCompleted && matchResult && (
                <div className="p-4 text-center border-top">
                  <div className="mb-2">
                    <i className="bi bi-trophy-fill text-warning fs-2"></i>
                  </div>
                  <h4 className="fw-bold mb-2">{matchResult}</h4>
                  <p className="section-label mb-0">Match completed</p>
                </div>
              )}

              {!firstInnings && !isCompleted && score && (
                <div className="p-3 text-center border-top">
                  <h5 className="mb-2">Target: {score.target} runs</h5>
                  <p className="mb-1">
                    <strong>{score.runsRequired}</strong> runs required from{' '}
                    <strong>{score.ballsRemaining}</strong> balls
                  </p>
                  <p className="section-label mb-0">
                    Required Run Rate: {Number(score.requiredRunRate).toFixed(2)}
                  </p>
                </div>
              )}

              {score?.inningsSummary && (
                <div className="p-3 border-top prediction-target-box" aria-live="polite">
                  <div className="fw-bold mb-1">
                    <i className="bi bi-stars text-warning me-2"></i>
                    AI Innings Highlights
                  </div>
                  <div style={{ whiteSpace: 'pre-line', fontSize: '13px' }}>
                    {score.inningsSummary}
                  </div>
                </div>
              )}
            </>
          )}
        </section>

        <section id="commentary">
          <div className="section-heading">
            <h2>Ball-by-Ball Commentary</h2>
            <span className="section-label">
              Latest {deliveries.length} deliveries
            </span>
          </div>

          <div className="commentary-card" aria-live="polite">
            {deliveries.length === 0 ? (
              <div className="text-center py-4 text-secondary">
                No deliveries available yet.
              </div>
            ) : (
              deliveries.map((ball) => (
                <div className="commentary-item" key={ball.eventSequence}>
                  <div className="ball-number">
                    {ball.overNumber}.{ball.ballNumber}
                  </div>
                  <div className="ball-description">
                    <span className="ball-highlight">{getBallLabel(ball)}</span>
                    {' — '}
                    {ball.commentary || 'Delivery completed'}
                  </div>
                </div>
              ))
            )}
          </div>
        </section>

        <section id="chat" className="mt-4">
          <div className="section-heading">
            <h2>
              <i className="bi bi-chat-dots me-2"></i>
              Fan Chat
            </h2>
            <span className="section-label">{chatMessages.length} messages</span>
          </div>

          <div className="commentary-card card-chat p-3 p-md-4">
            <div className="d-flex justify-content-between align-items-center mb-3">
              <div>
                <h5 className="mb-1">Cricket Community</h5>
                <p className="section-label mb-0">
                  Share your match reactions with other fans.
                </p>
              </div>
              <span className="badge text-bg-success">
                <i className="bi bi-broadcast me-1"></i>
                Live Chat
              </span>
            </div>

            <div
              ref={chatBoxRef}
              className="chat-messages-box"
              aria-live="polite"
            >
              {chatMessages.length === 0 ? (
                <div className="text-center text-secondary py-5">
                  <i className="bi bi-chat-square-text fs-2"></i>
                  <p className="mt-2 mb-0">
                    No messages yet. Start the conversation!
                  </p>
                </div>
              ) : (
                chatMessages.map((chat) => (
                  <div key={chat.id} className="mb-3">
                    <div className="d-flex justify-content-between align-items-center gap-2">
                      <strong
                        className={
                          currentUserName === chat.username ? 'text-warning' : ''
                        }
                      >
                        <i className="bi bi-person-circle me-2"></i>
                        {chat.username}
                        {currentUserName === chat.username && (
                          <small className="ms-2">(You)</small>
                        )}
                      </strong>
                      <small className="text-secondary">
                        {formatChatTime(chat.createdAt)}
                      </small>
                    </div>
                    <div className="mt-1 text-break">{chat.message}</div>
                  </div>
                ))
              )}
            </div>

            {!auth?.token ? (
              <div className="alert alert-info mb-0">
                <i className="bi bi-info-circle me-2"></i>
                Sign in or create a fan account above to send chat messages.
              </div>
            ) : (
              <form onSubmit={handleChatSubmit}>
                <div className="d-flex gap-2">
                  <input
                    type="text"
                    className="form-control"
                    placeholder="Share your match reaction..."
                    value={chatInput}
                    onChange={(event) => {
                      setChatInput(event.target.value);
                      setChatError('');
                    }}
                    maxLength={500}
                    disabled={chatLoading}
                    aria-label="Chat message"
                  />
                  <button
                    type="submit"
                    className="btn-primary-custom"
                    disabled={chatLoading || !chatInput.trim()}
                  >
                    {chatLoading ? (
                      <span className="spinner-border spinner-border-sm"></span>
                    ) : (
                      <>
                        <i className="bi bi-send me-1"></i>
                        Send
                      </>
                    )}
                  </button>
                </div>

                <div className="d-flex justify-content-between mt-2">
                  {chatError && (
                    <small className="text-danger" role="alert">
                      {chatError}
                    </small>
                  )}
                  <small className="text-secondary ms-auto">
                    {chatInput.length}/500
                  </small>
                </div>
              </form>
            )}
          </div>
        </section>

        {matchSlug && <AskMatch matchSlug={matchSlug} />}

        <section className="row g-3 mt-3" id="predictions">
          <div className="col-md-6">
            <div className="commentary-card card-predict p-4 h-100">
              <h5>
                <i className="bi bi-graph-up me-2"></i>
                Next Over Prediction
              </h5>

              <p className="section-label">
                Predict how many runs will be scored in the upcoming over.
              </p>

              <div className="rounded-3 p-3 my-3 prediction-target-box">
                <div className="section-label">Prediction target</div>
                <h4 className="fw-bold mb-1">
                  Innings {predictionInnings} · Over {openOver + 1}
                </h4>
                <div className="section-label">
                  {isCompleted
                    ? 'Match completed'
                    : canPredict
                      ? 'Predict before this over starts'
                      : 'Prediction window closed'}
                </div>
              </div>

              {!auth?.token ? (
                <div className="alert alert-info mt-3">
                  Sign in or create a fan account above to submit a prediction.
                </div>
              ) : isCompleted ? (
                <div className="alert alert-secondary mt-3">
                  Predictions are closed because the match has ended.
                </div>
              ) : myOverPrediction ? (
                <div className="alert alert-success mt-3">
                  <i className="bi bi-check-circle me-2"></i>
                  Your prediction is saved for this over.
                  <div className="mt-2 fw-bold">
                    Your choice: {myOverPrediction.bucket}
                  </div>
                  <small>
                    {myOverPrediction.scored
                      ? `Points earned: ${myOverPrediction.points}`
                      : 'Waiting for this over to finish.'}
                  </small>
                </div>
              ) : !canPredict ? (
                <div className="alert alert-warning mt-3">
                  <i className="bi bi-lock me-2"></i>
                  This prediction window is closed.
                </div>
              ) : (
                <form onSubmit={handlePredictionSubmit} className="mt-3">
                  <div className="d-grid gap-2">
                    {['0-5', '6-10', '11+'].map((bucket) => (
                      <button
                        key={bucket}
                        type="button"
                        className={
                          selectedBucket === bucket
                            ? 'btn-primary-custom'
                            : 'btn-outline-custom'
                        }
                        onClick={() => {
                          setSelectedBucket(bucket);
                          setPredictionErrorState(null);
                          setPredictionSuccessState(null);
                        }}
                        aria-pressed={selectedBucket === bucket}
                      >
                        {bucket} runs
                      </button>
                    ))}
                  </div>

                  {predictionError && (
                    <div className="alert alert-danger mt-3" role="alert">
                      {predictionError}
                    </div>
                  )}

                  {predictionSuccess && (
                    <div className="alert alert-success mt-3" role="status">
                      {predictionSuccess}
                    </div>
                  )}

                  <button
                    type="submit"
                    className="btn-primary-custom w-100 mt-3"
                    disabled={predictionLoading || !selectedBucket}
                  >
                    {predictionLoading ? 'Submitting...' : 'Submit Over Prediction'}
                  </button>

                  <p className="section-label text-center mt-3 mb-0">
                    Exact bucket: 10 points · Adjacent bucket: 3 points
                  </p>
                </form>
              )}
            </div>
          </div>

          <div className="col-md-6">
            <div className="commentary-card card-predict p-4 h-100">
              <h5>
                <i className="bi bi-people me-2"></i>
                Community Predictions
              </h5>

              <p className="section-label">
                See what other cricket fans predicted for each over.
              </p>

              <div className="d-flex justify-content-between align-items-center my-3">
                <span className="section-label">Total predictions</span>
                <span className="badge text-bg-warning">
                  {overPredictions.length}
                </span>
              </div>

              {overPredictions.length === 0 ? (
                <p className="text-secondary text-center py-3">
                  No predictions submitted yet. Be the first!
                </p>
              ) : (
                <div className="prediction-list">
                  {[...overPredictions]
                    .sort((a, b) => b.id - a.id)
                    .slice(0, 20)
                    .map((prediction) => (
                      <div
                        key={prediction.id}
                        className="border-bottom py-3"
                      >
                        <div className="d-flex justify-content-between align-items-center gap-2">
                          <strong>
                            <i className="bi bi-person-circle me-2"></i>
                            {prediction.username}
                          </strong>
                          <span className="badge text-bg-warning">
                            {prediction.bucket} runs
                          </span>
                        </div>

                        <div className="d-flex justify-content-between mt-2">
                          <small className="section-label">
                            Innings {prediction.innings}, Over{' '}
                            {Number(prediction.over) + 1}
                          </small>
                          <small
                            className={
                              prediction.scored
                                ? 'text-success fw-semibold'
                                : 'text-secondary'
                            }
                          >
                            {prediction.scored
                              ? `${prediction.points} pts`
                              : 'Pending'}
                          </small>
                        </div>
                      </div>
                    ))}
                </div>
              )}
            </div>
          </div>
        </section>

        <section id="leaderboard" className="mt-3">
          <div className="commentary-card card-leaderboard p-4">
            <div className="d-flex justify-content-between align-items-center flex-wrap gap-2">
              <h5 className="mb-0">
                <i className="bi bi-trophy me-2"></i>
                Leaderboard
              </h5>
              <span className="badge text-bg-warning">Top 10 Fans</span>
            </div>

            <p className="section-label mt-2 mb-3">
              Earn points for accurate over predictions and compete
              with other cricket fans.
            </p>

            {leaderboardLoading ? (
              <div className="text-center py-4">
                <div className="spinner-border text-warning"></div>
                <p className="section-label mt-2">Loading leaderboard...</p>
              </div>
            ) : leaderboardError ? (
              <div className="alert alert-danger mb-0" role="alert">
                {leaderboardError}
              </div>
            ) : leaderboard.length === 0 ? (
              <div className="text-center py-4 text-secondary">
                No leaderboard entries yet. Submit a prediction to compete!
              </div>
            ) : (
              <div className="prediction-list">
                {leaderboard.slice(0, 10).map((player) => (
                  <div
                    key={player.username}
                    className="d-flex justify-content-between align-items-center border-bottom py-3"
                  >
                    <div className="d-flex align-items-center gap-3">
                      <span className="fw-bold">
                        {player.rank === 1
                          ? '🥇'
                          : player.rank === 2
                            ? '🥈'
                            : player.rank === 3
                              ? '🥉'
                              : `#${player.rank}`}
                      </span>
                      <div>
                        <div className="fw-semibold">{player.username}</div>
                        <div className="section-label">Cricket Fan</div>
                      </div>
                    </div>
                    <span className="fw-bold text-warning">
                      {player.totalPoints} pts
                    </span>
                  </div>
                ))}
              </div>
            )}
          </div>
        </section>

      </main>

      <nav className="mobile-bottom-nav" aria-label="Mobile quick navigation">
        <a href="#live"><i className="bi bi-trophy"></i><span>Match</span></a>
        <a href="#commentary"><i className="bi bi-list-ul"></i><span>Balls</span></a>
        <a href="#chat"><i className="bi bi-chat-dots"></i><span>Chat</span></a>
        <a href="#ask-match"><i className="bi bi-stars"></i><span>Ask AI</span></a>
        <a href="#predictions"><i className="bi bi-graph-up"></i><span>Predict</span></a>
        <a href="#leaderboard"><i className="bi bi-award"></i><span>Ranks</span></a>
      </nav>

      <button
        type="button"
        className={`scroll-top-btn ${scrolled ? 'is-visible' : ''}`}
        onClick={() => window.scrollTo({ top: 0, behavior: 'smooth' })}
        aria-label="Scroll to top"
      >
        <i className="bi bi-arrow-up"></i>
      </button>

      <footer className="site-footer">
        <div className="footer-inner">
          <div className="footer-grid">
            <div>
              <div className="footer-brand">
                &lt;Krikbuzz <span>Live/&gt;</span>
              </div>
              <p className="footer-desc">
                Real-time cricket match centre powered by WebSocket replay,
                live over predictions, moderated fan chat, and grounded AI analytics.
              </p>
            </div>

            <div>
              <div className="footer-heading">Match Sections</div>
              <div className="footer-links">
                <a href="#live">Live Scoreboard</a>
                <a href="#commentary">Ball-by-Ball</a>
                <a href="#chat">Fan Chat</a>
                <a href="#ask-match">Ask AI</a>
                <a href="#predictions">Over Predictions</a>
                <a href="#leaderboard">Leaderboard</a>
              </div>
            </div>

            <div>
              <div className="footer-heading">Live Telemetry</div>
              <p className="footer-desc">
                Status: {matchStatus} · Stream: {connectionStatus}
              </p>
            </div>
          </div>

          <div className="footer-bottom">
            © 2026 Krikbuzz Live · Built with React, Spring Boot & Groq AI
          </div>
        </div>
      </footer>

    </div>
  );
}

export default App;
