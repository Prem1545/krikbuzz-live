import { useRef, useState } from 'react';
import { apiClient, extractErrorMessage } from '../services/api';
import './AskMatch.css';

const suggestedQuestions = [
  'What is the current score?',
  'Who is the top scorer?',
  'How many runs are needed to win?',
  'Which team is in a stronger position?'
];

function AskMatch({ matchSlug }) {
  const [question, setQuestion] = useState('');
  const [answer, setAnswer] = useState('');
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState('');
  const [listening, setListening] = useState(false);
  const recognitionRef = useRef(null);

  const speechSupported =
    typeof window !== 'undefined' &&
    Boolean(window.SpeechRecognition || window.webkitSpeechRecognition);

  const ttsSupported =
    typeof window !== 'undefined' && Boolean(window.speechSynthesis);

  const handleVoiceInput = () => {
    const SpeechRec =
      window.SpeechRecognition || window.webkitSpeechRecognition;
    if (!SpeechRec) return;

    if (listening && recognitionRef.current) {
      recognitionRef.current.stop();
      setListening(false);
      return;
    }

    const recognition = new SpeechRec();
    recognition.lang = 'en-US';
    recognition.interimResults = false;
    recognition.maxAlternatives = 1;

    recognition.onresult = (event) => {
      const transcript = event.results?.[0]?.[0]?.transcript || '';
      if (transcript) {
        setQuestion(transcript.slice(0, 500));
        setError('');
      }
    };

    recognition.onerror = () => {
      setListening(false);
      setError('Could not capture voice input. Please type your question.');
    };

    recognition.onend = () => {
      setListening(false);
    };

    recognitionRef.current = recognition;
    setError('');
    setListening(true);
    recognition.start();
  };

  const handleSpeakAnswer = () => {
    if (!ttsSupported || !answer) return;
    window.speechSynthesis.cancel();
    const utterance = new SpeechSynthesisUtterance(answer);
    utterance.rate = 1.02;
    window.speechSynthesis.speak(utterance);
  };

  const handleAsk = async (event) => {
    event.preventDefault();

    const trimmedQuestion = question.trim();

    if (!trimmedQuestion || loading || !matchSlug) {
      return;
    }

    setLoading(true);
    setError('');
    setAnswer('');

    try {
      const response = await apiClient.post(
        `/api/matches/${encodeURIComponent(matchSlug)}/ask`,
        {
          question: trimmedQuestion
        }
      );

      const aiAnswer = response.data?.answer;

      if (!aiAnswer) {
        throw new Error('The AI did not return an answer.');
      }

      // Display plain text safely without injecting HTML.
      setAnswer(
        aiAnswer.replace(/\*\*(.*?)\*\*/g, '$1')
      );
    } catch (err) {
      console.error('Ask Match error:', err);

      setError(
        extractErrorMessage(
          err,
          'Unable to get an answer. Please try again.'
        )
      );
    } finally {
      setLoading(false);
    }
  };

  return (
    <section id="ask-match" className="ask-match-section">
      <div className="ask-match-card">

        <div className="ask-match-header">
          <div className="ask-match-icon">
            <i className="bi bi-stars"></i>
          </div>

          <div>
            <h2>Ask the Match</h2>
            <p>
              Your AI cricket assistant. Ask questions about
              the match and get intelligent answers.
            </p>
          </div>

          <span className="ask-match-badge">
            <i className="bi bi-robot me-1"></i>
            AI POWERED
          </span>
        </div>

        <div className="ask-match-content">

          <div className="ask-match-suggestions">
            <p>Try asking:</p>

            <div className="ask-match-chips">
              {suggestedQuestions.map((item) => (
                <button
                  type="button"
                  key={item}
                  className="ask-match-chip"
                  onClick={() => {
                    setQuestion(item);
                    setError('');
                  }}
                  disabled={loading}
                >
                  {item}
                </button>
              ))}
            </div>
          </div>

          <form onSubmit={handleAsk}>
            <label
              htmlFor="ask-match-question"
              className="visually-hidden"
            >
              Ask a question about the match
            </label>

            <div className="ask-match-input-area">
              <textarea
                id="ask-match-question"
                value={question}
                onChange={(event) => {
                  setQuestion(event.target.value);
                  setError('');
                }}
                placeholder="Ask anything about this match..."
                maxLength={500}
                rows={3}
                disabled={loading}
              />

              <div className="ask-match-input-footer">
                <span>{question.length}/500</span>

                <div className="d-flex align-items-center gap-2">
                  {speechSupported && (
                    <button
                      type="button"
                      className="ask-voice-btn"
                      onClick={handleVoiceInput}
                      disabled={loading}
                      aria-label={listening ? 'Stop voice input' : 'Ask by voice'}
                      title={listening ? 'Stop listening' : 'Speak your question'}
                    >
                      <i className={`bi ${listening ? 'bi-mic-mute-fill' : 'bi-mic-fill'} me-1`}></i>
                      {listening ? 'Listening...' : 'Voice'}
                    </button>
                  )}

                  <button
                    type="submit"
                    disabled={loading || !question.trim()}
                  >
                    {loading ? (
                      <>
                        <span className="spinner-border spinner-border-sm me-2"></span>
                        Thinking...
                      </>
                    ) : (
                      <>
                        <i className="bi bi-send-fill me-2"></i>
                        Ask AI
                      </>
                    )}
                  </button>
                </div>
              </div>
            </div>
          </form>

          {error && (
            <div className="ask-match-error" role="alert">
              <i className="bi bi-exclamation-circle me-2"></i>
              {error}
            </div>
          )}

          {loading && (
            <div className="ask-match-loading" role="status">
              <span className="spinner-border spinner-border-sm"></span>
              <span>Analyzing the latest match information...</span>
            </div>
          )}

          {answer && !loading && (
            <div className="ask-match-answer" aria-live="polite">
              <div className="ask-match-answer-heading d-flex justify-content-between align-items-center">
                <span>
                  <i className="bi bi-stars me-2"></i>
                  AI Match Insight
                </span>
                {ttsSupported && (
                  <button
                    type="button"
                    className="btn btn-sm btn-outline-secondary"
                    onClick={handleSpeakAnswer}
                    aria-label="Read answer aloud"
                  >
                    <i className="bi bi-volume-up me-1"></i>
                    Listen
                  </button>
                )}
              </div>

              <p>{answer}</p>
            </div>
          )}

        </div>
      </div>
    </section>
  );
}

export default AskMatch;
