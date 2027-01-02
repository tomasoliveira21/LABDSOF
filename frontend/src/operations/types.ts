import type { categories, entranceStates, permissions, poiTypes, priorities, reportTypes, requestStatuses, taskStatuses } from "./labels";
import type { eventStatuses } from "../session/MembershipList";

export type Category = keyof typeof categories;
export type Priority = keyof typeof priorities;
export type RequestStatus = keyof typeof requestStatuses;
export type EventStatus = keyof typeof eventStatuses;
export type Permission = keyof typeof permissions;
export type ReportType = keyof typeof reportTypes;

export type EventInfo = {
  eventId: string;
  name: string;
  organiserName: string;
  dates: { start: string; end: string };
  status: EventStatus;
  description: string;
  joinLink?: string;
};
export type EventSummary = Omit<EventInfo, "description" | "joinLink"> & { eventAdmins: string[] };
export type Member = { userId: string; displayName: string; role: "EventAdmin" | "RegularUser"; teamIds: string[] };
export type TeamPermission = { permission: Permission; reportTypes?: ReportType[] };
export type Team = { teamId: string; name: string; handledCategories: Category[]; permissions: TeamPermission[] };
export type Point = { x: number; y: number };
export type Position = Point & { mapVersion: number };
/** Marked on the map, or the phone's position with its accuracy (US-23 AC-2). */
export type RequestLocation = Position & { source: "Map" | "Gps"; accuracyMetres: number | null };
/** Set by the team on an entrance; absent until then (US-59). */
export type EntranceStatus = { state: keyof typeof entranceStates; updatedAt: string };
export type PointOfInterest = {
  poiId: string; type: keyof typeof poiTypes; name: string; position: Point; entranceStatus?: EntranceStatus;
};
/** A place on the image and where it is on the ground; a version has none or three (ADR-007 decision 6). */
export type ReferencePoint = { position: Point; latitude: number; longitude: number };
export type MapVersion = {
  version: number; uploadedAt: string; pointsOfInterest: PointOfInterest[]; referencePoints: ReferencePoint[];
};
export type ParticipantRequest = { id: string; description: string; status: RequestStatus; updatedAt: string };
export type ControlRequest = Omit<ParticipantRequest, "description"> & {
  /** Null, as the location, once the author deleted the account (US-05). */
  description: string | null;
  category: Category | null;
  priority: Priority | null;
  location: RequestLocation | null;
  defaultTeamId: string | null;
  routedTeamId: string | null;
  triage: {
    state: "Pending" | "Suggested" | "NotTriaged" | "Accepted" | "Changed";
    suggestedCategory: Category | null;
    suggestedPriority: Priority | null;
    suggestedReason: string | null;
    notTriagedReason: string | null;
  };
};
export type FieldTask = {
  id: string;
  purpose: "Assist" | "Verify" | "Fix";
  status: keyof typeof taskStatuses;
  teamId: string;
  acceptedBy: string | null;
  target: { id: string; description: string | null; category: Category | null; location: RequestLocation | null };
  updatedAt: string;
};
