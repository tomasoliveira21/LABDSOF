import { useState } from "react";
import type { FormEvent } from "react";
import { awaitProjection, eventApi, writeApi } from "./api";
import { categories, permissions, reportTypes } from "./labels";
import type { Member, Permission, ReportType, Team, TeamPermission } from "./types";
import { Feedback, Loading } from "./ui";
import { useAction, useApi } from "./useApi";

function TeamEditor({ eventId, team, onRefresh, editable }: {
  eventId: string; team: Team; onRefresh: () => void; editable: boolean;
}) {
  const [review, setReview] = useState(team.permissions.some(item => item.permission === "Reports.Review"));
  const edit = useAction();
  const access = useAction();
  const remove = useAction();
  const path = `${eventApi(eventId)}/teams/${team.teamId}` as const;

  function editTeam(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const values = new FormData(event.currentTarget);
    void edit.run(async () => {
      await writeApi(path, "PATCH", { name: values.get("name"), handledCategories: values.getAll("category") });
      onRefresh();
    }, "Equipa atualizada.");
  }

  function setPermissions(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const values = new FormData(event.currentTarget);
    const selected = values.getAll("permission") as Permission[];
    const types = values.getAll("reportType") as ReportType[];
    const changes: TeamPermission[] = selected.map(permission => permission === "Reports.Review"
      ? { permission, reportTypes: types } : { permission });
    void access.run(async () => {
      await writeApi(`${path}/permissions`, "PUT", changes);
      onRefresh();
    }, "Permissões guardadas.");
  }

  return <li className="member-ops-team">
    <details>
      <summary>{team.name}</summary>
      {!editable ? <ul>{team.permissions.map(({ permission }) => <li key={permission}>{permissions[permission]}</li>)}</ul>
        : <div className="member-ops-grid">
        <form onSubmit={editTeam} className="member-ops-form">
          <label>Nome da equipa<input name="name" defaultValue={team.name} required maxLength={100} /></label>
          <fieldset className="member-ops-choice">
            <legend>Categorias de ajuda</legend>
            {Object.entries(categories).map(([category, label]) => <label key={category}>
              <input type="checkbox" name="category" value={category}
                defaultChecked={team.handledCategories.some(handled => handled === category)} />{label}
            </label>)}
          </fieldset>
          <button type="submit" disabled={edit.busy}>Guardar equipa</button>
          <Feedback {...edit} />
        </form>
        <form onSubmit={setPermissions} className="member-ops-form">
          <fieldset className="member-ops-choice">
            <legend>Permissões da equipa</legend>
            {Object.entries(permissions).map(([permission, label]) => <label key={permission}>
              <input type="checkbox" name="permission" value={permission}
                defaultChecked={team.permissions.some(item => item.permission === permission)}
                onChange={event => {
                  if (permission === "Reports.Review") setReview(event.currentTarget.checked);
                }} />{label}
            </label>)}
          </fieldset>
          {review && <fieldset className="member-ops-choice">
            <legend>Tipos de ocorrência que a equipa pode rever</legend>
            {Object.entries(reportTypes).map(([type, label]) => <label key={type}>
              <input type="checkbox" name="reportType" value={type} defaultChecked={team.permissions
                .find(item => item.permission === "Reports.Review")?.reportTypes?.some(item => item === type)} />{label}
            </label>)}
          </fieldset>}
          <button type="submit" disabled={access.busy}>Guardar permissões</button>
          <Feedback {...access} />
        </form>
      </div>}
      {editable && <div className="member-ops-actions">
        <button type="button" className="member-ops-danger" disabled={remove.busy} onClick={() => {
          if (!window.confirm(`Remover a equipa «${team.name}» deste evento?`)) return;
          void remove.run(async () => {
            await writeApi(path, "DELETE");
            onRefresh();
          });
        }}>Remover equipa</button>
        <Feedback {...remove} />
      </div>}
    </details>
  </li>;
}

function MemberTeams({ eventId, teams }: { eventId: string; teams: Team[] }) {
  const [role, setRole] = useState("");
  const [teamFilter, setTeamFilter] = useState("");
  const [memberId, setMemberId] = useState("");
  const [teamId, setTeamId] = useState("");
  const changes = useAction();
  const base = eventApi(eventId);
  const filters = new URLSearchParams();
  if (role) filters.set("role", role);
  if (teamFilter) filters.set("teamId", teamFilter);
  const members = useApi<Member[]>(`${base}/members${filters.size ? `?${filters}` : ""}`);
  const member = members.data?.find(candidate => candidate.userId === memberId);
  const team = teams.find(candidate => candidate.teamId === teamId);
  const belongs = Boolean(member?.teamIds.includes(teamId));

  function changeMembership(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (!member || !team) return;
    void changes.run(async () => {
      await awaitProjection(() => writeApi(`${base}/members/${member.userId}/teams/${team.teamId}`, belongs ? "DELETE" : "PUT"));
      members.refresh();
    }, belongs ? "Membro removido da equipa." : "Membro adicionado à equipa.");
  }

  return <section className="member-ops-section">
    <h3>Membros do evento</h3>
    <div className="member-ops-fields">
      <label>Filtrar por função<select value={role} onChange={event => setRole(event.target.value)}>
        <option value="">Todas</option><option value="EventAdmin">EventAdmin</option><option value="RegularUser">Participante</option>
      </select></label>
      <label>Filtrar por equipa<select value={teamFilter} onChange={event => setTeamFilter(event.target.value)}>
        <option value="">Todas</option>
        {teams.map(team => <option key={team.teamId} value={team.teamId}>{team.name}</option>)}
      </select></label>
    </div>
    {members.loading && <Loading />}
    <Feedback error={members.error} retry={members.refresh} />
    {members.data?.length === 0 && <p>Sem membros para estes filtros.</p>}
    {!!members.data?.length && <form className="member-ops-form" onSubmit={changeMembership}>
      <div className="member-ops-fields">
        <label>Membro<select required value={member?.userId ?? ""} onChange={event => setMemberId(event.target.value)}>
          <option value="">Selecionar membro</option>
          {members.data.map(item => <option key={item.userId} value={item.userId}>{item.displayName}</option>)}
        </select></label>
        <label>Equipa do membro<select required value={team?.teamId ?? ""} onChange={event => setTeamId(event.target.value)}>
          <option value="">Selecionar equipa</option>
          {teams.map(item => <option key={item.teamId} value={item.teamId}>{item.name}</option>)}
        </select></label>
      </div>
      {member && <p>{member.displayName} · {member.role === "EventAdmin" ? "EventAdmin" : "Participante"} ·
        {" "}{teams.filter(item => member.teamIds.includes(item.teamId)).map(item => item.name).join(", ") || "Sem equipa"}</p>}
      <button type="submit" disabled={!member || !team || changes.busy}>
        {belongs ? "Remover membro da equipa" : "Adicionar membro à equipa"}
      </button>
    </form>}
    <Feedback {...changes} />
  </section>;
}

export default function TeamAdmin({ eventId, editable }: { eventId: string; editable: boolean }) {
  const path = `${eventApi(eventId)}/teams` as const;
  const teams = useApi<Team[]>(path);
  const create = useAction();

  function createTeam(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const form = event.currentTarget;
    const name = new FormData(form).get("name");
    void create.run(async () => {
      await writeApi(path, "POST", { name });
      form.reset();
      teams.refresh();
    }, "Equipa criada.");
  }

  return <section className="member-ops-section">
    <h2>Equipas e membros</h2>
    {editable && <form className="member-ops-form" onSubmit={createTeam}>
      <label>Nome da nova equipa<input name="name" required maxLength={100} /></label>
      <button type="submit" className="member-primary" disabled={create.busy}>Criar equipa</button>
    </form>}
    <Feedback {...create} />
    {teams.loading && <Loading />}
    <Feedback error={teams.error} retry={teams.refresh} />
    {teams.data?.length === 0 && <p>O evento ainda não tem equipas.</p>}
    <ul className="member-ops-list">{teams.data?.map(team =>
      <TeamEditor key={team.teamId} eventId={eventId} team={team} onRefresh={teams.refresh} editable={editable} />
    )}</ul>
    <MemberTeams eventId={eventId} teams={teams.data ?? []} />
  </section>;
}
