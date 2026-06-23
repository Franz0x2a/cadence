import { useParams } from "react-router-dom";
import { TaskPage } from "./inbox-page";

export function ListPage() {
  const { listId } = useParams();
  const currentListId = listId ?? "personal";
  const title = currentListId === "personal" ? "个人" : currentListId;

  return (
    <TaskPage
      title={title}
      taskQuery={{ listId: currentListId }}
      createContext={{ listId: currentListId }}
      emptyLabel="这个清单暂无任务"
    />
  );
}
