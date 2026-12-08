import { createRoot } from 'react-dom/client'
import './index.css'
import App from './App.jsx'

// No StrictMode: it deliberately double-mounts effects in dev to surface impure
// code, but for a WebSocket connection that means two real connections to the
// gateway on every login, which is a correctness risk this app doesn't need to
// take on just for that dev-time check.
createRoot(document.getElementById('root')).render(<App />)
