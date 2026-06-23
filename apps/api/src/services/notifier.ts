export interface NotificationMessage {
  title: string;
  body: string;
}

export interface Notifier {
  send(message: NotificationMessage): Promise<void>;
}
