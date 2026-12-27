
import { useState } from 'react';
import axios from 'axios';
import './AskMatch.css';

const API_URL =
  import.meta.env.VITE_API_BASE_URL || 'http://localhost:8080';

const suggestedQuestions = [
  'What is the current score?',
  'How many runs are needed to win?',
  'Summarize the recent deliveries.',
  'Which team is in a stronger position?'
];

function AskMatch({ matchSlug }) {
  const [question, setQuestion] = useState('');
  const [answer, setAnswer] = useState('');
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState('');

  const handleAsk = async (event) => {
    event.preventDefault();

    const trimmedQuestion = question.trim();

    if (!trimmedQuestion || loading) {
      return;
    }

    setLoading(true);
    setError('');
    setAnswer('');

    try {
      const response = await axios.post(
        `${API_URL}/api/ask/match/${matchSlug}`,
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
        err.response?.data?.message ||
        err.response?.data?.error ||
        err.message ||
        'Unable to get an answer. Please try again.'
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
              <div className="ask-match-answer-heading">
                <i className="bi bi-stars me-2"></i>
                AI Match Insight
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
