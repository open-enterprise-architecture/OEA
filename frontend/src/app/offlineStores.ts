import { offlineStore } from '../features/diagram/offline/offlineStore'
import { documentLogoutStore } from '../features/documentation/offline/documentHost'
import { solutionLogoutStore } from '../features/solution/offline/host'
import { registerLogoutStores } from '../shared/offline/logout'

// The logout asks about the changes of the device stores, those of diagrams (US-164), solutions (US-169) and chapters (US-179), and deletes them
// (design D7 of us-169-offline-solution-saving). The app shell names the stores, so that `shared` knows no feature.
export function registerOfflineStores(): void {
  registerLogoutStores([() => offlineStore(), () => solutionLogoutStore(), () => documentLogoutStore()])
}
