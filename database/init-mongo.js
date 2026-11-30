// MongoDB initialization script for SmartCross
// Executed automatically by mongo:7.0 on first container startup

const dbName = 'smartcross';
const smartDb = db.getSiblingDB(dbName);

const collections = [
  'phataks',
  'trains',
  'train_schedules',
  'train_phatak_mappings',
  'predictions',
  'phatak_predictions',
  'gate_events',
  'alerts',
  'audit_logs',
  'historical_train_observations',
  'prediction_evaluations',
  'train_live_snapshots',
  'system_settings',
  'notification_subscriptions'
];

collections.forEach((name) => {
  if (!smartDb.getCollectionNames().includes(name)) {
    smartDb.createCollection(name);
  }
});

// Core lookup indexes
smartDb.phataks.createIndex({ number: 1 }, { unique: true });
smartDb.trains.createIndex({ trainNumber: 1 }, { unique: true });
smartDb.train_schedules.createIndex({ trainNumber: 1 }, { unique: true });
smartDb.train_phatak_mappings.createIndex({ trainNumber: 1, phatakNumber: 1 });
smartDb.system_settings.createIndex({ key: 1 }, { unique: true });

// Time-series / query indexes
smartDb.predictions.createIndex({ createdAt: -1 });
smartDb.phatak_predictions.createIndex({ phatakNumber: 1, timestamp: -1 });
smartDb.gate_events.createIndex({ phatakNumber: 1, timestamp: -1 });
smartDb.alerts.createIndex({ createdAt: -1 });
smartDb.audit_logs.createIndex({ timestamp: -1 });
smartDb.train_live_snapshots.createIndex({ trainNumber: 1, capturedAt: -1 });

print('SmartCross MongoDB database initialized successfully.');
