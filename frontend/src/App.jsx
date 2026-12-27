
import { useEffect, useState } from 'react';
import axios from 'axios';
import { Client } from '@stomp/stompjs';
import './App.css';
import AskMatch from './components/AskMatch';

const API_URL =
  import.meta.env.VITE_API_BASE_URL || 'http://localhost:8080';

function App() {
  const [match, setMatch] = useState(null);
  const [score, setScore] = useState(null);
  const [deliveries, setDeliveries] = useState([]);
  const [connectionStatus, setConnectionStatus] = useState('CONNECTING');
  const [theme, setTheme] = useState('light');
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState('');

  const [guest, setGuest] = useState(() => {
    try {
      const savedGuest = JSON.parse(localStorage.getItem('krikbuzzGuest'));
      return savedGuest?.id && savedGuest?.username && savedGuest?.guestToken
        ? savedGuest
        : null;
    } catch {
      return null;
    }
  });

  const [username, setUsername] = useState('');
  const [guestLoading, setGuestLoading] = useState(false);
  const [guestError, setGuestError] = useState('');

  const [overPredictions, setOverPredictions] = useState([]);
  const [selectedBucket, setSelectedBucket] = useState('');
  const [predictionLoading, setPredictionLoading] = useState(false);
  const [predictionError, setPredictionError] = useState('');
  const [predictionSuccess, setPredictionSuccess] = useState('');

  const [leaderboard, setLeaderboard] = useState([]);
  const [leaderboardLoading, setLeaderboardLoading] = useState(true);
  const [leaderboardError, setLeaderboardError] = useState('');

  const [chatMessages, setChatMessages] = useState([]);
  const [chatInput, setChatInput] = useState('');
  const [chatLoading, setChatLoading] = useState(false);
  const [chatError, setChatError] = useState('');

  async function handleGuestRegister(event) {
    event.preventDefault();
    const cleanUsername = username.trim();

    if (cleanUsername.length < 3 || cleanUsername.length > 20) {
      setGuestError('Username must be between 3 and 20 characters.');
      return;
    }

    try {
      setGuestLoading(true);
      setGuestError('');

      const response = await axios.post(
        `${API_URL}/api/guests/register`,
        { username: cleanUsername }
      );

      localStorage.setItem('krikbuzzGuest', JSON.stringify(response.data));
      setGuest(response.data);
      setUsername('');
    } catch (err) {
      setGuestError(
        err.response?.data?.message ||
        err.response?.data?.error ||
        'Unable to register. Try another username.'
      );
    } finally {
      setGuestLoading(false);
    }
  }

  function handleGuestLogout() {
    localStorage.removeItem('krikbuzzGuest');
    setGuest(null);
    setGuestError('');
    setPredictionError('');
    setPredictionSuccess('');
    setSelectedBucket('');
    setChatInput('');
    setChatError('');
  }

  // Load available matches.
  useEffect(() => {
    let active = true;

    axios.get(`${API_URL}/api/matches`)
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
      })
      .catch(() => {
        if (active) setError('Unable to connect to the cricket server.');
      })
      .finally(() => {
        if (active) setLoading(false);
      });

    return () => {
      active = false;
    };
  }, []);

  // Load match data, chat history and connect WebSocket.
  useEffect(() => {
    if (!match) return;

    let active = true;
    let stompClient;

    async function connectToLiveMatch() {
      try {
        const scoreResponse = await axios.get(
          `${API_URL}/api/matches/${match.id}/score`
        );

        if (!active) return;
        setScore(scoreResponse.data);

        const ballsResponse = await axios.get(
          `${API_URL}/api/matches/${match.id}/balls`
        );

        if (!active) return;

        const ballData = Array.isArray(ballsResponse.data)
          ? ballsResponse.data
          : ballsResponse.data?.balls || [];

        setDeliveries(ballData.slice(-10));
      } catch (err) {
        console.error('Unable to load match data:', err);
      }

      try {
        const chatResponse = await axios.get(
          `${API_URL}/api/chat/match/${match.id}`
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

      const wsUrl = API_URL.replace(/^http/, 'ws') + '/stomp';

      stompClient = new Client({
        brokerURL: wsUrl,
        reconnectDelay: 5000,
        heartbeatIncoming: 10000,
        heartbeatOutgoing: 10000,

        onConnect: () => {
          if (!active) return;

          setConnectionStatus('CONNECTED');

          stompClient.subscribe(
            `/topic/matches/${match.slug}`,
            (message) => {
              const update = JSON.parse(message.body);

              setScore((previous) => ({
                ...previous,
                ...update
              }));

              if (update.matchStatus) {
                setMatch((previous) => ({
                  ...previous,
                  status: update.matchStatus
                }));
              }

              if (update.eventSequence !== undefined) {
                setDeliveries((previous) => {
                  const updated = [
                    ...previous.filter(
                      (ball) =>
                        ball.eventSequence !== update.eventSequence
                    ),
                    update
                  ];
                  return updated.slice(-10);
                });
              }
            }
          );

          stompClient.subscribe(
            `/topic/matches/${match.slug}/chat`,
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

        onDisconnect: () => {
          if (active) setConnectionStatus('DISCONNECTED');
        },

        onWebSocketClose: () => {
          if (active) setConnectionStatus('RECONNECTING');
        },

        onStompError: (frame) => {
          console.error('STOMP error:', frame.headers.message);
          if (active) setConnectionStatus('ERROR');
        }
      });

      stompClient.onWebSocketError = (err) => {
        console.error('WebSocket error:', err);
      };

      stompClient.activate();
    }

    connectToLiveMatch();

    return () => {
      active = false;
      if (stompClient) stompClient.deactivate();
    };
  }, [match?.id, match?.slug]);

  // Refresh score.
  useEffect(() => {
    if (!match?.id) return;

    let active = true;

    async function refreshScore() {
      try {
        const response = await axios.get(
          `${API_URL}/api/matches/${match.id}/score`
        );
        if (active) setScore(response.data);
      } catch (err) {
        console.error('Unable to refresh score:', err);
      }
    }

    refreshScore();
    const interval = setInterval(refreshScore, 3000);

    return () => {
      active = false;
      clearInterval(interval);
    };
  }, [match?.id]);

  // Refresh predictions.
  useEffect(() => {
    if (!match?.id) return;

    let active = true;

    async function loadOverPredictions() {
      try {
        const response = await axios.get(
          `${API_URL}/api/matches/${match.id}/predictions`
        );

        if (!active) return;

        setOverPredictions(
          Array.isArray(response.data)
            ? response.data
            : response.data?.predictions || []
        );
      } catch (err) {
        console.error('Unable to load over predictions:', err);
        if (active) {
          setPredictionError('Unable to load community predictions.');
        }
      }
    }

    loadOverPredictions();
    const interval = setInterval(loadOverPredictions, 4000);

    return () => {
      active = false;
      clearInterval(interval);
    };
  }, [match?.id]);

  // Refresh leaderboard.
  useEffect(() => {
    if (!match?.id) return;

    let active = true;

    async function loadLeaderboard() {
      try {
        const response = await axios.get(
          `${API_URL}/api/matches/${match.id}/leaderboard`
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
  }, [match?.id]);

  // Send chat message.
  async function handleChatSubmit(event) {
    event.preventDefault();

    if (!guest) {
      setChatError('Please join the community before chatting.');
      return;
    }

    if (!match?.id) {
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

      const response = await axios.post(
        `${API_URL}/api/chat/match/${match.id}`,
        { message: cleanMessage },
        { headers: { 'X-Guest-Token': guest.guestToken } }
      );

      setChatMessages((previous) => {
        if (previous.some((item) => item.id === response.data.id)) {
          return previous;
        }
        return [...previous, response.data].slice(-100);
      });

      setChatInput('');
    } catch (err) {
      setChatError(
        err.response?.data?.message ||
        err.response?.data?.error ||
        'Unable to send your message. Please try again.'
      );
    } finally {
      setChatLoading(false);
    }
  }

  // Submit prediction for the upcoming over.
  async function handlePredictionSubmit(event) {
    event.preventDefault();

    if (!guest) {
      setPredictionError('Please join the community before predicting.');
      return;
    }

    if (!match?.id || !score) {
      setPredictionError('Match information is not available.');
      return;
    }

    if (!selectedBucket) {
      setPredictionError('Please select a runs bucket.');
      return;
    }

    if (isCompleted || !canPredict) {
      setPredictionError(
        'This prediction window is closed. The target over has started.'
      );
      return;
    }

    if (myOverPrediction) {
      setPredictionError('You have already predicted this over.');
      return;
    }

    try {
      setPredictionLoading(true);
      setPredictionError('');
      setPredictionSuccess('');

      const response = await axios.post(
        `${API_URL}/api/matches/${match.id}/predictions`,
        {
          innings: predictionInnings,
          over: openOver,
          bucket: selectedBucket
        },
        {
          headers: {
            'X-Guest-Token': guest.guestToken
          }
        }
      );

      setOverPredictions((previous) => [
        ...previous.filter((item) => item.id !== response.data.id),
        response.data
      ]);

      setSelectedBucket('');

      setPredictionSuccess(
        `Your prediction for innings ${predictionInnings}, over ${openOver + 1} has been saved!`
      );
    } catch (err) {
      setPredictionError(
        err.response?.data?.message ||
        err.response?.data?.error ||
        'Unable to submit your prediction. Please try again.'
      );
    } finally {
      setPredictionLoading(false);
    }
  }

  function toggleTheme() {
    setTheme((current) => current === 'light' ? 'dark' : 'light');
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

  const currentInnings = score?.inningsNumber || 1;
  const firstInnings = currentInnings === 1;

  const firstTeam = match?.teamA || 'Team A';
  const secondTeam = match?.teamB || 'Team B';

  const matchStatus =
    score?.matchStatus || match?.status || 'LOADING';

  const isCompleted = matchStatus.toUpperCase() === 'COMPLETED';

  const legalBalls = Number(score?.legalBalls ?? 0);

  /*
   * PREDICTION WINDOW CALCULATION
   *
   * Use the actual latest delivery's over number.
   * Do not use legalBalls % 6 because wides and no-balls
   * do not count as legal balls.
   */

  const inningsEnded =
    legalBalls >= 120 || Number(score?.wickets ?? 0) >= 10;

  const predictionInnings =
    currentInnings === 1 && inningsEnded
      ? 2
      : currentInnings;

  const latestBallInCurrentInnings = [...deliveries]
    .reverse()
    .find(
      (ball) =>
        Number(ball.inningsNumber) === Number(predictionInnings)
    );

  const openOver = latestBallInCurrentInnings
    ? Number(latestBallInCurrentInnings.overNumber) + 1
    : 0;

  // The upcoming over is open until its first delivery appears.
  const canPredict =
    Boolean(score) &&
    !isCompleted &&
    openOver < 20;

  const myOverPrediction = overPredictions.find(
    (prediction) =>
      guest &&
      prediction.username === guest.username &&
      Number(prediction.innings) === Number(predictionInnings) &&
      Number(prediction.over) === Number(openOver)
  );

  function getMatchResult() {
    if (!score || !isCompleted || currentInnings !== 2) return '';

    if (score.totalRuns >= score.target && score.target > 0) {
      return `${secondTeam} won by ${10 - score.wickets} wickets`;
    }

    if (score.totalRuns === score.firstInningsRuns) {
      return 'Match tied';
    }

    const runsDifference = score.firstInningsRuns - score.totalRuns;
    return `${firstTeam} won by ${runsDifference} runs`;
  }

  const matchResult = score?.matchResult || getMatchResult();

  return (
    <div className="app-container" data-theme={theme}>

      <header className="topbar">
        <div className="brand">
          <i className="bi bi-broadcast-pin brand-icon"></i>
          Krikbuzz <span>Live</span>
        </div>

        <nav className="nav-links">
          <a href="#live">Match</a>
          <a href="#commentary">Commentary</a>
          <a href="#chat">Fan Chat</a>
          <a href="#ask-match">Ask AI</a>
          <a href="#predictions">Predictions</a>
          <a href="#leaderboard">Leaderboard</a>
        </nav>

        <div className="d-flex align-items-center gap-2">
          {guest && (
            <div className="guest-profile">
              <div className="guest-avatar">
                <i className="bi bi-person-fill"></i>
              </div>
              <span>{guest.username}</span>
              <button
                className="btn btn-sm btn-outline-secondary"
                onClick={handleGuestLogout}
                title="Logout"
                aria-label="Logout"
              >
                <i className="bi bi-box-arrow-right"></i>
              </button>
            </div>
          )}

          <button
            className="btn btn-outline-secondary btn-sm"
            onClick={toggleTheme}
            aria-label="Toggle theme"
          >
            <i className={`bi ${theme === 'light' ? 'bi-moon-stars' : 'bi-sun'}`}></i>
            <span className="ms-2">
              {theme === 'light' ? 'Dark' : 'Light'}
            </span>
          </button>
        </div>
      </header>

      <main className="main-container">

        <section className="page-heading">
          <div className="live-indicator">
            <span className="live-dot"></span>
            {isCompleted ? 'CRICKET MATCH CENTRE' : 'LIVE CRICKET CENTRE'}
          </div>
          <h1>Every Ball. Every Moment.</h1>
          <p>Follow the action, track the score and experience cricket live.</p>
        </section>

        <section className="guest-section">
          {!guest ? (
            <div className="guest-welcome">
              <div>
                <h3>Join the Krikbuzz Community</h3>
                <p>
                  Choose your cricket fan username and participate
                  in predictions, chat and leaderboards.
                </p>
              </div>

              <form className="guest-form" onSubmit={handleGuestRegister}>
                <input
                  type="text"
                  className="guest-input"
                  placeholder="Enter username"
                  value={username}
                  onChange={(event) => setUsername(event.target.value)}
                  minLength={3}
                  maxLength={20}
                  required
                  aria-label="Guest username"
                />
                <button
                  type="submit"
                  className="guest-button"
                  disabled={guestLoading}
                >
                  {guestLoading ? 'Joining...' : 'Join Match Centre'}
                </button>
              </form>

              {guestError && (
                <div className="guest-error w-100" role="alert">
                  {guestError}
                </div>
              )}
            </div>
          ) : (
            <div className="guest-welcome">
              <div>
                <h3>Welcome to Krikbuzz, {guest.username}!</h3>
                <p>
                  You're now part of the cricket community.
                  Get ready to predict and compete!
                </p>
              </div>
              <span className="badge text-bg-success">
                <i className="bi bi-check-circle me-1"></i>
                Guest joined
              </span>
            </div>
          )}
        </section>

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
                <span>
                  <i className="bi bi-activity me-2"></i>
                  {isCompleted ? 'MATCH ENDED' : connectionStatus}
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

          <div className="commentary-card">
            {deliveries.length === 0 ? (
              <div className="text-center py-4 text-secondary">
                No deliveries available.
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

          <div className="commentary-card p-3 p-md-4">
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
              className="chat-messages"
              aria-live="polite"
              style={{
                height: '320px',
                overflowY: 'auto',
                border: '1px solid var(--accent-border, #dee2e6)',
                borderRadius: '12px',
                padding: '14px',
                marginBottom: '16px'
              }}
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
                          guest?.username === chat.username ? 'text-warning' : ''
                        }
                      >
                        <i className="bi bi-person-circle me-2"></i>
                        {chat.username}
                        {guest?.username === chat.username && (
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

            {!guest ? (
              <div className="alert alert-info mb-0">
                <i className="bi bi-info-circle me-2"></i>
                Join the Krikbuzz community to send chat messages.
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
                    className="btn btn-warning fw-semibold"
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

        {match?.slug && <AskMatch matchSlug={match.slug} />}

        <section className="row g-3 mt-3" id="predictions">
          <div className="col-md-6">
            <div className="commentary-card p-4 h-100">
              <h5>
                <i className="bi bi-graph-up me-2"></i>
                Next Over Prediction
              </h5>

              <p className="section-label">
                Predict how many runs will be scored in the upcoming over.
              </p>

              <div
                className="rounded-3 p-3 my-3"
                style={{
                  background: 'var(--accent-bg, #fff7ed)',
                  border: '1px solid var(--accent-border, #fed7aa)'
                }}
              >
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

              {!guest ? (
                <div className="alert alert-info mt-3">
                  Join the Krikbuzz community to submit a prediction.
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
                        className={`btn ${
                          selectedBucket === bucket
                            ? 'btn-warning'
                            : 'btn-outline-secondary'
                        }`}
                        onClick={() => {
                          setSelectedBucket(bucket);
                          setPredictionError('');
                          setPredictionSuccess('');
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
                    className="btn btn-warning w-100 mt-3 fw-semibold"
                    disabled={predictionLoading || !selectedBucket}
                  >
                    {predictionLoading ? 'Submitting...' : 'Submit Over Prediction'}
                  </button>

                  <p className="section-label text-center mt-3 mb-0">
                    Exact bucket: 10 points · Adjacent bucket: 3 points
                  </p>
                </form>
              )}

              {predictionError && !guest && (
                <div className="alert alert-danger mt-3">
                  {predictionError}
                </div>
              )}
            </div>
          </div>

          <div className="col-md-6">
            <div className="commentary-card p-4 h-100">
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
          <div className="commentary-card p-4">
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
                    key={player.rank}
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

      <footer className="app-footer">
        © 2026 Krikbuzz Live. Built for cricket fans.
      </footer>

    </div>
  );
}

export default App;
