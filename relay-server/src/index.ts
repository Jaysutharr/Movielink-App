import { startRelayServer } from './server.js';

async function main() {
  const handle = await startRelayServer();
  const { config } = handle;

  // Log operational readiness only — never log secrets such as HOST_REGISTRATION_KEY
  console.log(
    `MovieLink Relay listening on port ${handle.port} (publicBaseUrlConfigured=${config.publicBaseUrlConfigured}, trustProxy=${config.trustProxySetting}, authRequired=${config.hostRegistrationKey.length > 0})`,
  );

  if (process.env.NODE_ENV === 'production') {
    if (!config.publicBaseUrlConfigured || config.publicBaseUrl.includes('example.com')) {
      console.warn(
        'WARNING: PUBLIC_BASE_URL is not set to a real public HTTPS domain. Set PUBLIC_BASE_URL=https://<your-domain> in production.',
      );
    } else if (!config.publicBaseUrl.startsWith('https://')) {
      console.warn(
        'WARNING: PUBLIC_BASE_URL does not use https://. Android release builds require HTTPS/WSS.',
      );
    }
  }

  let exiting = false;
  const shutdown = async (signal: string) => {
    if (exiting) return;
    exiting = true;
    console.log(`Received ${signal}; draining MovieLink Relay...`);
    try {
      await handle.close();
      console.log('MovieLink Relay shutdown complete.');
      process.exit(0);
    } catch (err) {
      console.error('Error during MovieLink Relay shutdown:', err);
      process.exit(1);
    }
  };

  process.on('SIGINT', () => void shutdown('SIGINT'));
  process.on('SIGTERM', () => void shutdown('SIGTERM'));
}

main().catch((err) => {
  console.error('Failed to start MovieLink Relay:', err);
  process.exit(1);
});
